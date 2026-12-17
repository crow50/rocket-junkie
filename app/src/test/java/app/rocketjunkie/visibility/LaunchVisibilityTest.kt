package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.parsedFixture
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: what a Launch shows about Visibility: an estimate, a prompt to set Home, or nothing.
 * The fixture's Launches all lift off from Cape Canaveral.
 */
@RunWith(RobolectricTestRunner::class)
class LaunchVisibilityTest {
    private val nearThePad = GeoPoint(28.4, -80.6)
    private val launches = parsedFixture().launches.associateBy { it.id }

    /** Date TBD, Time TBD, and tries that are over. */
    private val withoutVisibility = listOf("3", "4", "5", "6", "7", "9", "10", "11", "14", "15", "17")

    @Test
    fun aLaunchAtAKnownHourIsEstimatedFromHome() {
        val shown = launchVisibility(launches.getValue("1"), nearThePad) as LaunchVisibility.Estimated

        assertEquals(Visibility.Possible, shown.estimate.visibility)
    }

    @Test
    fun withoutAHomeItAsksForOne() {
        assertEquals(LaunchVisibility.NeedsHome, launchVisibility(launches.getValue("1"), home = null))
    }

    @Test
    fun aLaunchWithNoVisibilityShowsNothingWithOrWithoutAHome() {
        for (id in withoutVisibility) {
            assertEquals("Launch $id", null, launchVisibility(launches.getValue(id), nearThePad))
            assertEquals("Launch $id", null, launchVisibility(launches.getValue(id), home = null))
        }
    }

    @Test
    fun aLaunchWithNoPadPositionShowsNothing() {
        assertEquals(null, launchVisibility(launches.getValue("1").copy(padPosition = null), home = null))
    }
}
