package app.rocketjunkie.weather

import android.content.Context
import app.rocketjunkie.visibility.GeoPoint
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Where the choice and the last forecast are kept between runs. */
interface OwnSkyPersistence {
    fun enabled(): Boolean

    fun setEnabled(on: Boolean)

    fun loadForecast(): SkyForecast?

    /** Null forgets it. */
    fun saveForecast(forecast: SkyForecast?)
}

class InMemoryOwnSkyPersistence : OwnSkyPersistence {
    private var on = false
    private var saved: SkyForecast? = null

    override fun enabled() = on

    override fun setEnabled(on: Boolean) {
        this.on = on
    }

    override fun loadForecast() = saved

    override fun saveForecast(forecast: SkyForecast?) {
        saved = forecast
    }
}

/**
 * "Weather where you are" (issue #16, part 3): off until the user turns it on, and then the only thing
 * that sends anything about the user. It sends Home rounded to one decimal (about 11 km), and with it the
 * phone's address, to the National Weather Service or MET Norway, and never to our server. Turning it off
 * deletes the forecast that was kept. The forecast feeds the Visibility estimate as the sky cover at Home.
 */
class OwnSky(
    private val persistence: OwnSkyPersistence,
    private val fetcher: SkyFetcher,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val lock = Any()
    private val _enabled = MutableStateFlow(persistence.enabled())
    private val _forecast = MutableStateFlow(if (persistence.enabled()) persistence.loadForecast() else null)

    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** The forecast for Home as last fetched, or null: off, no Home, not fetched yet, or the service failed. */
    val forecast: StateFlow<SkyForecast?> = _forecast.asStateFlow()

    fun setEnabled(on: Boolean) = synchronized(lock) {
        persistence.setEnabled(on)
        _enabled.value = on
        if (!on) {
            persistence.saveForecast(null)
            _forecast.value = null
        }
    }

    /**
     * Fetches the forecast for [home] if the user opted in and what is held is for another place or has
     * expired. Blocking work runs off the main thread. A failure keeps what is held, until it expires.
     */
    suspend fun refresh(home: GeoPoint?) {
        if (!_enabled.value) return
        if (home == null) {
            synchronized(lock) {
                persistence.saveForecast(null)
                _forecast.value = null
            }
            return
        }
        val now = clock.instant()
        val held = _forecast.value
        val lat = roundedForWeather(home.latitude)
        val lon = roundedForWeather(home.longitude)
        val samePlace = held != null && held.latitude == lat && held.longitude == lon
        if (samePlace && now < held!!.expiresAt) return
        val fetched = withContext(Dispatchers.IO) { fetcher.forecast(home.latitude, home.longitude, now) }
        synchronized(lock) {
            // Switched off, or Home moved, while the answer was on its way: it is not wanted.
            if (!_enabled.value) return
            val next = fetched ?: held?.takeIf { samePlace && now < it.expiresAt }
            persistence.saveForecast(next)
            _forecast.value = next
        }
    }
}

/** Keeps the choice and the forecast in the app's private preferences. */
class SharedPreferencesOwnSkyPersistence(context: Context) : OwnSkyPersistence {
    private val prefs = context.getSharedPreferences("own_sky", Context.MODE_PRIVATE)

    override fun enabled() = prefs.getBoolean(ENABLED, false)

    override fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(ENABLED, on).apply()
    }

    override fun loadForecast(): SkyForecast? {
        val text = prefs.getString(FORECAST, null) ?: return null
        return try {
            val o = JSONObject(text)
            val points = o.getJSONArray("points")
            SkyForecast(
                latitude = o.getDouble("lat"),
                longitude = o.getDouble("lon"),
                source = o.getString("source"),
                credit = if (o.isNull("credit")) null else o.getString("credit"),
                retrievedAt = java.time.Instant.ofEpochSecond(o.getLong("retrieved")),
                expiresAt = java.time.Instant.ofEpochSecond(o.getLong("expires")),
                points = List(points.length()) { i -> points.getJSONArray(i).let { it.getLong(0) to it.getInt(1) } },
            )
        } catch (e: JSONException) {
            null
        }
    }

    override fun saveForecast(forecast: SkyForecast?) {
        prefs.edit().apply {
            if (forecast == null) {
                remove(FORECAST)
            } else {
                putString(
                    FORECAST,
                    JSONObject()
                        .put("lat", forecast.latitude).put("lon", forecast.longitude)
                        .put("source", forecast.source).put("credit", forecast.credit ?: JSONObject.NULL)
                        .put("retrieved", forecast.retrievedAt.epochSecond).put("expires", forecast.expiresAt.epochSecond)
                        .put("points", JSONArray().also { a -> forecast.points.forEach { a.put(JSONArray().put(it.first).put(it.second)) } })
                        .toString(),
                )
            }
        }.apply()
    }

    private companion object {
        const val ENABLED = "enabled"
        const val FORECAST = "forecast"
    }
}
