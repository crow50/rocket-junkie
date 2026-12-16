package app.rocketjunkie.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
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
 * Where the device is now, from the network provider, for the user to set as Home. Uses only the
 * coarse location permission. Calls [onResult] once, on the main thread, with null when there is no
 * location to be had; not at all after [cancel].
 *
 * It asks for a current location rather than taking the last one the phone knew, which may be hours
 * and many miles old.
 */
@SuppressLint("MissingPermission") // checked just below
fun requestCoarseLocation(context: Context, cancel: CancellationSignal, onResult: (GeoPoint?) -> Unit) {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    // Phones without network location have no such provider at all.
    if (!hasCoarseLocationPermission(context) || LocationManager.NETWORK_PROVIDER !in locationManager.allProviders) {
        return onResult(null)
    }
    LocationManagerCompat.getCurrentLocation(
        locationManager,
        LocationManager.NETWORK_PROVIDER,
        cancel,
        ContextCompat.getMainExecutor(context),
    ) { location -> onResult(location?.let { GeoPoint(it.latitude, it.longitude) }) }
}
