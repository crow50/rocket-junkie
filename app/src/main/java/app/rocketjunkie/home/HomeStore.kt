package app.rocketjunkie.home

import android.content.Context
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Home, kept only on this device: in the app's private preferences, which are excluded from backup
 * (android:allowBackup="false"). Nothing here reaches the network; Home is never sent to our server.
 */
class HomeStore(
    context: Context,
    /** Told that Home was set or cleared, never where ([UsageEvent]); a no-op unless the app wires it. */
    private val onEvent: (UsageEvent) -> Unit = {},
) {
    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    private val _updates = MutableStateFlow(home())

    /** Home now and after every change made through this store. */
    val updates: StateFlow<GeoPoint?> = _updates.asStateFlow()

    fun home(): GeoPoint? {
        if (!prefs.contains(LATITUDE) || !prefs.contains(LONGITUDE)) return null
        return GeoPoint(
            latitude = Double.fromBits(prefs.getLong(LATITUDE, 0)),
            longitude = Double.fromBits(prefs.getLong(LONGITUDE, 0)),
        )
    }

    /** Sets Home. Throws IllegalArgumentException for a point that is not on the globe. */
    fun setHome(point: GeoPoint) {
        require(point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0) { "Not a place on Earth: $point" }
        prefs.edit()
            .putLong(LATITUDE, point.latitude.toRawBits())
            .putLong(LONGITUDE, point.longitude.toRawBits())
            .apply()
        _updates.value = point
        onEvent(UsageEvent.HomeSet)
    }

    fun clear() {
        prefs.edit().clear().apply()
        _updates.value = null
        onEvent(UsageEvent.HomeCleared)
    }

    private companion object {
        const val LATITUDE = "latitude"
        const val LONGITUDE = "longitude"
    }
}
