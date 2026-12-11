package app.rocketjunkie.home

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Seam: Home taken from the device's location, with the coarse location permission only. */
@RunWith(RobolectricTestRunner::class)
class DeviceLocationTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun deviceIsAt(latitude: Double, longitude: Double) {
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowOf(locationManager).simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                this.latitude = latitude
                this.longitude = longitude
                time = System.currentTimeMillis()
            },
        )
    }

    @Test
    fun withCoarsePermissionTheDeviceLocationIsOffered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        deviceIsAt(28.39, -80.6)

        assertEquals(GeoPoint(28.39, -80.6), coarseDeviceLocation(context))
    }

    @Test
    fun withoutPermissionNoLocationIsOffered() {
        deviceIsAt(28.39, -80.6)

        assertNull(coarseDeviceLocation(context))
    }
}
