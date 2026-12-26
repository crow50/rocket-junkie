package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.parsedFixture
import app.rocketjunkie.weather.SkyForecast
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: what is kept with an answer to "Did you see it?" (#20 part 3). The fixture's Launch "9" lifts off from
 * Cape Canaveral at 06:00Z (1 AM local, dark).
 */
@RunWith(RobolectricTestRunner::class)
class SightingContextTest {
    private val nearThePad = GeoPoint(28.4, -80.6)
    private val launch: ApiLaunch = parsedFixture().launches.first { it.id == "9" }

    private fun sky(percent: Int) =
        SkyForecast(28.4, -80.6, "National Weather Service", null, Instant.EPOCH, Instant.EPOCH, listOf(launch.targetTime!!.epochSecond to percent))

    @Test
    fun keepsTheDistanceTheSunAndTheTuningTheEstimateHad() {
        val context = sightingContext(launch, nearThePad, VisibilityConfig.Default.copy(tunedPercent = 10), sky = null)!!

        assertTrue("distance ${context.distanceKm} km", context.distanceKm in 1..50)
        assertEquals(SunPosition.Night, context.sun)
        assertTrue("sun at ${context.sunElevationDegrees}", context.sunElevationDegrees < -18)
        assertEquals(10, context.tunedPercent)
    }

    @Test
    fun skyCoverIsUnknownUnlessTheUserOptedInToWeatherWhereTheyAre() {
        assertNull(sightingContext(launch, nearThePad, VisibilityConfig.Default, sky = null)!!.skyCoverPercent)
        assertEquals(35, sightingContext(launch, nearThePad, VisibilityConfig.Default, sky = sky(35))!!.skyCoverPercent)
    }

    @Test
    fun hasNoContextWithoutAHomeOrWithoutAnEstimate() {
        assertNull(sightingContext(launch, home = null, VisibilityConfig.Default, sky = null))
        assertNull(sightingContext(launch.copy(timeTbd = true, targetTimePrecision = "Day"), nearThePad, VisibilityConfig.Default, sky = null))
        assertNull(sightingContext(launch.copy(padPosition = null), nearThePad, VisibilityConfig.Default, sky = null))
    }

    @Test
    fun theDistanceIsToTheNearestKilometre() {
        val context = sightingContext(launch, GeoPoint(40.7, -74.0), VisibilityConfig.Default, sky = null)!!

        assertTrue("distance ${context.distanceKm} km", context.distanceKm in 1_400..1_600)
    }
}
