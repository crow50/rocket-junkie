package app.rocketjunkie.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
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
 * and many miles old.
 */
@SuppressLint("MissingPermission") // checked just below
fun requestCoarseLocation(context: Context, cancel: CancellationSignal, onResult: (GeoPoint?) -> Unit) {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = locationProvider(locationManager)
    if (!hasCoarseLocationPermission(context) || provider == null) return onResult(null)
    val executor = ContextCompat.getMainExecutor(context)
    val answer = { location: Location? -> onResult(location?.let { GeoPoint(it.latitude, it.longitude) }) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // High accuracy lets the fused provider use satellites when it has nothing else to go on. What
        // comes back is still only approximate: that is all the permission allows.
        val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        locationManager.getCurrentLocation(provider, request, cancel, executor) { answer(it) }
    } else {
        LocationManagerCompat.getCurrentLocation(locationManager, provider, cancel, executor) { answer(it) }
    }
}

/**
 * Which provider to ask. From Android 12 the fused one, which works from whatever the phone has. The
 * network provider is off on a phone whose owner never accepted the network location service, and
 * before Android 12 it is the only one a coarse permission may ask.
 */
private fun locationProvider(locationManager: LocationManager): String? {
    val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(LocationManager.FUSED_PROVIDER) else emptyList()
    return (fused + LocationManager.NETWORK_PROVIDER)
        .firstOrNull { it in locationManager.allProviders && locationManager.isProviderEnabled(it) }
}
