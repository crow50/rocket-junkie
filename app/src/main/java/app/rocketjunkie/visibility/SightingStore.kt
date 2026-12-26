package app.rocketjunkie.visibility

import android.content.Context
import app.rocketjunkie.telemetry.UsageEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Where the answers are kept between runs. */
interface SightingPersistence {
    fun load(): List<Sighting>

    fun save(sightings: List<Sighting>)
}

/** Answers that last only as long as the process, for a screen or test that needs no storage. */
class InMemorySightingPersistence : SightingPersistence {
    private var saved = emptyList<Sighting>()

    override fun load() = saved

    override fun save(sightings: List<Sighting>) {
        saved = sightings
    }
}

/**
 * The user's "Did you see it?" answers and what they tune, kept only on this device. Nothing here
 * reaches the network: the answers are never sent to our server (the app's private preferences are
 * excluded from backup too, android:allowBackup="false").
 */
class SightingStore(
    private val persistence: SightingPersistence,
    /** Told that a Launch was answered, never which one ([UsageEvent]); a no-op unless the app wires it. */
    private val onEvent: (UsageEvent) -> Unit = {},
) {
    private val lock = Any()
    private val _sightings = MutableStateFlow(persistence.load())
    private val _config = MutableStateFlow(VisibilityTuning.config(_sightings.value))

    /** The answers so far, in the order they were given. */
    val sightings: StateFlow<List<Sighting>> = _sightings.asStateFlow()

    /** The Visibility thresholds as the answers have tuned them. */
    val config: StateFlow<VisibilityConfig> = _config.asStateFlow()

    /**
     * Records the answer for [launchId], and why when it was "Didn't", with the [context] the estimate had (#20).
     * A Launch is answered once; a second answer is ignored.
     */
    fun answer(
        launchId: String,
        answer: SightingAnswer,
        reason: SightingReason? = null,
        context: SightingContext? = null,
    ): Unit = synchronized(lock) {
        if (_sightings.value.any { it.launchId == launchId }) return
        update(_sightings.value + Sighting(launchId, answer, reason.takeIf { answer == SightingAnswer.DidNot }, context))
        onEvent(
            when (answer) {
                SightingAnswer.Saw -> UsageEvent.SightingSaw
                SightingAnswer.DidNot -> UsageEvent.SightingDidNotSee
                SightingAnswer.Skipped -> UsageEvent.SightingSkipped
            },
        )
    }

    /** Restores the starting thresholds and forgets every answer, so each Launch can be asked about again. */
    fun reset() = synchronized(lock) { update(emptyList()) }

    private fun update(sightings: List<Sighting>) {
        persistence.save(sightings)
        _sightings.value = sightings
        _config.value = VisibilityTuning.config(sightings)
    }
}

/** Keeps the answers in the app's private preferences. */
class SharedPreferencesSightingPersistence(context: Context) : SightingPersistence {
    private val prefs = context.getSharedPreferences("sightings", Context.MODE_PRIVATE)

    override fun load(): List<Sighting> {
        val array = try {
            JSONArray(prefs.getString(ANSWERS, null) ?: return emptyList())
        } catch (e: JSONException) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { i ->
            val pair = array.optJSONArray(i) ?: return@mapNotNull null
            val answer = SightingAnswer.entries.firstOrNull { it.name == pair.optString(1) } ?: return@mapNotNull null
            val reason = SightingReason.entries.firstOrNull { it.name == pair.optString(2) }
            val context = pair.optJSONObject(3)?.let(::contextFrom)
            pair.optString(0).takeIf { it.isNotEmpty() }?.let { Sighting(it, answer, reason, context) }
        }
    }

    override fun save(sightings: List<Sighting>) {
        val array = JSONArray()
        sightings.forEach {
            array.put(JSONArray().put(it.launchId).put(it.answer.name).put(it.reason?.name ?: "").put(it.context?.let(::contextToJson) ?: JSONObject.NULL))
        }
        prefs.edit().putString(ANSWERS, array.toString()).apply()
    }

    private fun contextToJson(c: SightingContext) = JSONObject()
        .put("km", c.distanceKm)
        .put("sunDeg", c.sunElevationDegrees)
        .put("sun", c.sun.name)
        .put("sky", c.skyCoverPercent ?: JSONObject.NULL)
        .put("tuned", c.tunedPercent)

    /** A context that is incomplete or not understood is dropped; the answer itself is kept. */
    private fun contextFrom(o: JSONObject): SightingContext? {
        val sun = SunPosition.entries.firstOrNull { it.name == o.optString("sun") } ?: return null
        if (!o.has("km") || !o.has("sunDeg") || !o.has("tuned")) return null
        return SightingContext(
            distanceKm = o.optInt("km"),
            sunElevationDegrees = o.optInt("sunDeg"),
            sun = sun,
            skyCoverPercent = if (o.isNull("sky")) null else o.optInt("sky"),
            tunedPercent = o.optInt("tuned"),
        )
    }

    private companion object {
        const val ANSWERS = "answers"
    }
}
