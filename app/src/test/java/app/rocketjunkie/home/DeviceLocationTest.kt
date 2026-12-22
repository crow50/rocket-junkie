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
import java.time.Duration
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

    private fun only(vararg on: String) {
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .forEach { shadowOf(locationManager).setProviderEnabled(it, it in on) }
    }

    private fun fix(provider: String, latitude: Double, longitude: Double, ageMs: Long = 0) =
        Location(provider).apply {
            this.latitude = latitude
            this.longitude = longitude
            time = System.currentTimeMillis() - ageMs
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - ageMs * 1_000_000
        }

    private fun askNow(cancel: CancellationSignal = CancellationSignal()) {
        requestCoarseLocation(context, cancel) { answers += it }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitForTheFixToBeGivenUpOn() =
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(GIVE_UP_AFTER_MS))

    /** As on a phone whose owner never accepted location accuracy: no network or fused fix, only satellites. */
    @Test
    fun withNetworkAndFusedLocationOffTheGpsProviderIsAsked() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.GPS_PROVIDER)

        askNow()
        shadowOf(locationManager).simulateLocation(fix(LocationManager.GPS_PROVIDER, 28.39, -80.6))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    @Test
    fun theFirstFixWinsAndIsOfferedOnce() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)

        askNow()
        shadowOf(locationManager).simulateLocation(fix(LocationManager.NETWORK_PROVIDER, 28.39, -80.6))
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(locationManager).simulateLocation(fix(LocationManager.GPS_PROVIDER, 40.0, -75.0))
        shadowOf(Looper.getMainLooper()).idle()
        waitForTheFixToBeGivenUpOn()

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    @Test
    fun withNothingAnsweringARecentLastKnownLocationIsOffered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER)
        shadowOf(locationManager).simulateLocation(
            fix(LocationManager.NETWORK_PROVIDER, 28.39, -80.6, ageMs = 5 * 60 * 1000),
        )

        askNow()
        assertEquals(emptyList<GeoPoint?>(), answers)
        waitForTheFixToBeGivenUpOn()

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    @Test
    fun aLastKnownLocationHoursOldIsNotOffered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER)
        shadowOf(locationManager).simulateLocation(
            fix(LocationManager.NETWORK_PROVIDER, 28.39, -80.6, ageMs = 3 * 60 * 60 * 1000),
        )

        askNow()
        waitForTheFixToBeGivenUpOn()

        assertEquals(listOf<GeoPoint?>(null), answers)
    }

    @Test
    fun withEveryProviderOffNoLocationIsOffered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only()

        askNow()

        assertEquals(listOf<GeoPoint?>(null), answers)
    }

    @Test
    fun aCancelledRequestIsNeverAnswered() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        val cancel = CancellationSignal()

        askNow(cancel)
        cancel.cancel()
        shadowOf(locationManager).simulateLocation(fix(LocationManager.GPS_PROVIDER, 28.39, -80.6))
        shadowOf(Looper.getMainLooper()).idle()
        waitForTheFixToBeGivenUpOn()

        assertEquals(emptyList<GeoPoint?>(), answers)
    }

    @Test
    fun aRecentLastKnownLocationIsOfferedAtOnceAndTheFreshFixStillComes() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER)
        shadowOf(locationManager).setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            fix(LocationManager.NETWORK_PROVIDER, 28.0, -80.0, ageMs = 10 * 60 * 1000),
        )
        val estimates = mutableListOf<GeoPoint>()

        requestCoarseLocation(context, CancellationSignal(), onEstimate = { estimates += it }) { answers += it }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(GeoPoint(28.0, -80.0)), estimates)
        assertEquals(emptyList<GeoPoint?>(), answers)

        shadowOf(locationManager).simulateLocation(fix(LocationManager.NETWORK_PROVIDER, 28.39, -80.6))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(GeoPoint(28.39, -80.6)), answers)
    }

    @Test
    fun withNoFreshFixTheEstimateIsTheAnswerAfterTheTimeout() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER)
        shadowOf(locationManager).setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            fix(LocationManager.NETWORK_PROVIDER, 28.0, -80.0, ageMs = 10 * 60 * 1000),
        )
        val estimates = mutableListOf<GeoPoint>()

        requestCoarseLocation(context, CancellationSignal(), onEstimate = { estimates += it }) { answers += it }
        waitForTheFixToBeGivenUpOn()

        assertEquals(listOf(GeoPoint(28.0, -80.0)), estimates)
        assertEquals(listOf(GeoPoint(28.0, -80.0)), answers)
    }

    @Test
    fun withoutAnyLastKnownLocationThereIsNoEstimate() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        only(LocationManager.NETWORK_PROVIDER)
        val estimates = mutableListOf<GeoPoint>()

        requestCoarseLocation(context, CancellationSignal(), onEstimate = { estimates += it }) { answers += it }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(emptyList<GeoPoint>(), estimates)
    }
}
