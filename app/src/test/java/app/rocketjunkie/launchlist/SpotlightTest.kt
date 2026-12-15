package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** Seam: which Launch gets the large card at the top of the list. */
@RunWith(RobolectricTestRunner::class)
class SpotlightTest {
    private val rows = LaunchTiming.rows(parsedFixture().launches, NOW, Duration.ofHours(24))
    /** The fixture's rows with these ids, in the list's own order. */
    private fun only(vararg ids: String) = rows.filter { it.launch.id in ids }

    @Test
    fun aLaunchInFlightTakesTheSpotlight() {
        // Two Overdue Launches come before it by time.
        assertEquals("8", LaunchTiming.spotlight(rows)?.launch?.id)
    }

    @Test
    fun otherwiseTheSoonestCountdownNotAnOverdueLaunch() {
        assertEquals("13", LaunchTiming.spotlight(only("15", "14", "13", "1"))?.launch?.id)
    }

    @Test
    fun withNothingToCountDownToTheFirstOfNextUpTakesIt() {
        assertEquals("15", LaunchTiming.spotlight(only("15", "3"))?.launch?.id)
    }

    @Test
    fun aDateTbdOrFinishedLaunchNeverDoes() {
        assertNull(LaunchTiming.spotlight(only("6", "9")))
    }
}
