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

/**
 * The device's last known location from the network provider, for the user to set as Home. Uses
 * only the coarse location permission; returns null without it or when no location is known.
 */
@SuppressLint("MissingPermission") // checked just below
fun coarseDeviceLocation(context: Context): GeoPoint? {
    if (!hasCoarseLocationPermission(context)) return null
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    // Phones without network location have no such provider at all.
    if (LocationManager.NETWORK_PROVIDER !in locationManager.allProviders) return null
    val location = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: return null
    return GeoPoint(location.latitude, location.longitude)
}

/**
 * As [coarseDeviceLocation], but asks the device for a fix when none is known, which it often is not.
 * Calls [onResult] once, on the main thread, with null when there is no location to be had; not at
 * all after [cancel].
 */
@SuppressLint("MissingPermission") // checked just below
fun requestCoarseLocation(context: Context, cancel: CancellationSignal, onResult: (GeoPoint?) -> Unit) {
    coarseDeviceLocation(context)?.let { return onResult(it) }
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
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
