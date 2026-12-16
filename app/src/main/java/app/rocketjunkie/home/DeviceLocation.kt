package app.rocketjunkie.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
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
    LocationManagerCompat.getCurrentLocation(
        locationManager,
        provider,
        cancel,
        ContextCompat.getMainExecutor(context),
    ) { location -> onResult(location?.let { GeoPoint(it.latitude, it.longitude) }) }
}

/**
 * Which provider to ask. From Android 12 the fused one first: the network provider is off on a phone
 * whose owner never accepted location accuracy, while the fused one may still know where it is from
 * what other apps have asked. It cannot be made to use satellites: Android turns a coarse app's
 * requests into low-power ones. Before Android 12 the network provider is the only one a coarse
 * permission may ask.
 */
private fun locationProvider(locationManager: LocationManager): String? {
    val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(LocationManager.FUSED_PROVIDER) else emptyList()
    return (fused + LocationManager.NETWORK_PROVIDER)
        .firstOrNull { it in locationManager.allProviders && locationManager.isProviderEnabled(it) }
}
