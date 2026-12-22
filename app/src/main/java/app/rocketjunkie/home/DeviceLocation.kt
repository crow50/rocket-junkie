package app.rocketjunkie.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.rocketjunkie.visibility.GeoPoint

/** Whether the app may read the device's approximate location. */
fun hasCoarseLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Whether location is on at all; with it off there is nothing to ask for. */
fun isLocationSwitchedOn(context: Context): Boolean =
    LocationManagerCompat.isLocationEnabled(context.getSystemService(Context.LOCATION_SERVICE) as LocationManager)

/**
 * Where the device is now, for the user to set as Home. Uses only the coarse location permission.
 * Calls [onResult] once, on the main thread, with null when there is no location to be had; not at
 * all after [cancel].
 *
 * It asks for a current location rather than taking the last one the phone knew, which may be hours
 * and many miles old, and it asks every usable provider at once (see [providersToAsk]) so that one
 * that cannot answer, such as the network provider on a phone whose owner never accepted location
 * accuracy, does not leave Home unset. The first fix wins and the other requests are dropped.
 *
 * Waiting can take most of [GIVE_UP_AFTER_MS], so a recent last known location ([recentLastKnown])
 * is offered at once to [onEstimate], if there is one, while the fresh fix is still being looked
 * for. [onResult] then gives the fresh fix, or, when none comes in time, that last known location.
 */
@SuppressLint("MissingPermission") // checked just below
fun requestCoarseLocation(
    context: Context,
    cancel: CancellationSignal,
    onEstimate: (GeoPoint) -> Unit = {},
    onResult: (GeoPoint?) -> Unit,
) {
    if (!hasCoarseLocationPermission(context)) return onResult(null)
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = providersToAsk(locationManager)
    val signals = providers.map { CancellationSignal() }
    val handler = Handler(Looper.getMainLooper())
    var finished = false
    var unanswered = providers.size

    fun stop() {
        finished = true
        signals.forEach { it.cancel() }
    }

    fun finish(location: Location?) {
        if (finished) return
        stop()
        handler.removeCallbacksAndMessages(null)
        onResult((location ?: recentLastKnown(locationManager))?.let { GeoPoint(it.latitude, it.longitude) })
    }

    if (providers.isEmpty()) return finish(null)
    cancel.setOnCancelListener {
        stop()
        handler.removeCallbacksAndMessages(null)
    }
    if (!finished) recentLastKnown(locationManager)?.let { onEstimate(GeoPoint(it.latitude, it.longitude)) }
    providers.forEachIndexed { index, provider ->
        val answer = { location: Location? ->
            unanswered--
            if (location != null || unanswered == 0) finish(location)
        }
        try {
            LocationManagerCompat.getCurrentLocation(
                locationManager,
                provider,
                signals[index],
                ContextCompat.getMainExecutor(context),
            ) { location -> if (!finished) answer(location) }
        } catch (ignored: SecurityException) {
            // This provider is closed to an app with the coarse permission alone, on this Android.
            if (!finished) answer(null)
        }
    }
    handler.postDelayed({ finish(null) }, GIVE_UP_AFTER_MS)
}

/** How long to wait for a fix before settling for the last known location. */
internal const val GIVE_UP_AFTER_MS = 30_000L

/** A last known location older than this is too far from where the phone is now to be Home. */
internal const val LAST_KNOWN_MAX_AGE_MS = 30 * 60 * 1000L

/**
 * The providers worth asking, those the phone has and has switched on. From Android 12:
 * - the fused one, which may know where it is from what other apps have asked;
 * - the network one, which is off on a phone whose owner never accepted location accuracy;
 * - the GPS one, which needs neither. A coarse-only app gets a satellite fix too, but with the place
 *   blurred to coarse accuracy, so Home stays approximate. It is slow indoors, hence last.
 * Before Android 12 the network provider is the only one a coarse permission may ask: the GPS
 * provider answers a coarse-only app with a SecurityException.
 */
internal fun providersToAsk(locationManager: LocationManager): List<String> {
    val wanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
    } else {
        listOf(LocationManager.NETWORK_PROVIDER)
    }
    return wanted.filter { it in locationManager.allProviders && locationManager.isProviderEnabled(it) }
}

/** The newest location any provider last knew, if it is recent enough to still be where the phone is. */
@SuppressLint("MissingPermission") // only called once the permission is held
private fun recentLastKnown(locationManager: LocationManager): Location? {
    val oldestAllowed = SystemClock.elapsedRealtimeNanos() - LAST_KNOWN_MAX_AGE_MS * 1_000_000
    val providers = providersToAsk(locationManager) + LocationManager.PASSIVE_PROVIDER
    return providers.distinct()
        .mapNotNull {
            try {
                locationManager.getLastKnownLocation(it)
            } catch (ignored: SecurityException) {
                null
            }
        }
        .filter { it.elapsedRealtimeNanos >= oldestAllowed }
        .maxByOrNull { it.elapsedRealtimeNanos }
}
