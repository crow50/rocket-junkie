package app.rocketjunkie.home

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Seam: Home taken from the device's location, with the coarse location permission only. */
@RunWith(RobolectricTestRunner::class)
class DeviceLocationTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val answers = mutableListOf<GeoPoint?>()

    private fun ask() {
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        requestCoarseLocation(context, CancellationSignal()) { answers += it }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun deviceIsAt(latitude: Double, longitude: Double) {
        shadowOf(locationManager).simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                this.latitude = latitude
                this.longitude = longitude
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun withCoarsePermissionTheDeviceLocationIsOffered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

        ask()
        deviceIsAt(28.39, -80.6)

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    /** As on a phone whose owner never accepted the network location service: only the fused one answers. */
    @Test
    fun withNetworkLocationOffTheFusedProviderIsAsked() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(locationManager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowOf(locationManager).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)

        requestCoarseLocation(context, CancellationSignal()) { answers += it }
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(locationManager).simulateLocation(
            Location(LocationManager.FUSED_PROVIDER).apply {
                latitude = 28.39
                longitude = -80.6
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    @Test
    fun withoutPermissionNoLocationIsOffered() {
        ask()
        deviceIsAt(28.39, -80.6)

        assertEquals(listOf<GeoPoint?>(null), answers)
    }
}
