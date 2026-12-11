package app.rocketjunkie.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import app.rocketjunkie.visibility.GeoPoint

/**
 * The device's last known location from the network provider, for the user to set as Home. Uses
 * only the coarse location permission; returns null without it or when no location is known.
 */
@SuppressLint("MissingPermission") // checked just below
fun coarseDeviceLocation(context: Context): GeoPoint? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        return null
    }
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val location = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: return null
    return GeoPoint(location.latitude, location.longitude)
}
