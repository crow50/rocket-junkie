package app.rocketjunkie.telemetry

import java.time.Duration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Seam: when a start of the screen is the start of a session (#84), judged by a monotonic clock. */
class AppSessionsTest {
    private var now = 1_000_000L
    private val sessions = AppSessions({ now }, gap = Duration.ofMinutes(5))

    private fun minutes(n: Long) = Duration.ofMinutes(n).toMillis()

    @Test
    fun theFirstStartInAProcessIsASessionWhateverStateTheScreenWasRestoredFrom() {
        assertTrue(sessions.onStart())
    }

    @Test
    fun aReturnWithinTheGapIsTheSameSession() {
        sessions.onStart()
        sessions.onStop()
        now += minutes(5)
        assertFalse("exactly the gap is not longer than it", sessions.onStart())
    }

    @Test
    fun aReturnAfterMoreThanTheGapIsANewSession() {
        sessions.onStart()
        sessions.onStop()
        now += minutes(5) + 1
        assertTrue(sessions.onStart())
    }

    @Test
    fun theGapRunsFromTheLastStopNotFromTheFirstStart() {
        sessions.onStart()
        now += minutes(60) // an hour in the app
        sessions.onStop()
        now += minutes(2)
        assertFalse(sessions.onStart())
    }

    @Test
    fun aRotationIsNotASession() {
        sessions.onStart()
        sessions.onStop()
        now += 300
        assertFalse(sessions.onStart())
    }

    @Test
    fun aStartWithNoStopBetweenIsNotASession() {
        sessions.onStart()
        now += minutes(60)
        assertFalse(sessions.onStart())
    }

    @Test
    fun eachLongAbsenceStartsAnotherSession() {
        assertTrue(sessions.onStart())
        sessions.onStop()
        now += minutes(10)
        assertTrue(sessions.onStart())
        sessions.onStop()
        now += minutes(1)
        assertFalse(sessions.onStart())
        sessions.onStop()
        now += minutes(10)
        assertTrue(sessions.onStart())
    }
}
