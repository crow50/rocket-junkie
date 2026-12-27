package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.TimelineStep
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #55: the planned step a Launch should be at, from its timeline and the clock, between 40 minutes before liftoff and 15 after. The steps
 * are in the shape of Starship Flight 16's real timeline (booster steps after liftoff, the ship's 22 hours later); the Launches are SYNTHETIC.
 */
class FlightTrackerTest {
    private val t0 = Instant.parse("2026-12-21T21:10:35Z")
    private val steps = listOf(
        TimelineStep(-2_280, "Fueling begins", null),
        TimelineStep(-600, "Propellant load complete", null),
        TimelineStep(0, "Liftoff", null),
        TimelineStep(145, "Boostback burn", null),
        TimelineStep(389, "Booster landing", null),
        TimelineStep(80_000, "Ship landing", null),
        TimelineStep(-9_000, "Rollout", null),
    )

    private fun launch(
        state: LaunchState = LaunchState.GO,
        precision: String? = "Second",
        dateTbd: Boolean = false,
        timeTbd: Boolean = false,
        overdue: Boolean = false,
    ) = ApiLaunch(
        id = "46", name = "Starship Flight 16", status = "Go for Launch", targetTime = t0, targetTimePrecision = precision,
        dateTbd = dateTbd, timeTbd = timeTbd, windowEnd = null, rocket = null, padName = null, state = state, overdue = overdue,
    )

    private fun at(seconds: Long) = t0.plusSeconds(seconds)

    @Test
    fun showsNothingOutsideTheWindowOfFortyMinutesBeforeToFifteenAfter() {
        assertNull(FlightTracker.view(launch(), steps, at(-2_401)))
        assertEquals("Fueling begins", FlightTracker.view(launch(), steps, at(-2_400))?.next?.name)
        assertEquals("Booster landing", FlightTracker.view(launch(), steps, at(900))?.current?.name)
        assertNull(FlightTracker.view(launch(), steps, at(901)))
    }

    @Test
    fun theCurrentAndNextStepsComeFromTheClockAndTheWaitIsToTheNext() {
        val view = FlightTracker.view(launch(), steps, at(-700))!!
        assertEquals("Fueling begins", view.current?.name)
        assertEquals("Propellant load complete", view.next?.name)
        assertEquals(Duration.ofSeconds(100), view.untilNext)

        val after = FlightTracker.view(launch(state = LaunchState.IN_FLIGHT), steps, at(200))!!
        assertEquals("Boostback burn", after.current?.name)
        assertEquals("Booster landing", after.next?.name)
        assertEquals(Duration.ofSeconds(189), after.untilNext)
    }

    @Test
    fun beforeTheFirstStepOfTheWindowThereIsNoCurrentStepAndAfterTheLastThereIsNoNext() {
        val early = FlightTracker.view(launch(), steps.filter { it.offsetSeconds >= -600 }, at(-2_000))!!
        assertNull(early.current)
        assertEquals("Propellant load complete", early.next?.name)

        val late = FlightTracker.view(launch(state = LaunchState.IN_FLIGHT), steps, at(800))!!
        assertEquals("Booster landing", late.current?.name)
        assertNull(late.next)
        assertNull(late.untilNext)
    }

    @Test
    fun onlyTheStepsInsideTheWindowAreUsedSoALaterShipLandingOrAnEarlyRolloutIsNeverShown() {
        val view = FlightTracker.view(launch(state = LaunchState.IN_FLIGHT), steps, at(600))!!
        assertEquals("Booster landing", view.current?.name)
        assertNull(view.next)
        assertNull(FlightTracker.view(launch(), steps.filter { it.offsetSeconds < -2_400 || it.offsetSeconds > 900 }, at(0)))
    }

    @Test
    fun noStepsNoTracker() {
        assertNull(FlightTracker.view(launch(), emptyList(), at(0)))
        assertNull(FlightTracker.view(launch(), null, at(0)))
    }

    @Test
    fun aHoldAScrubAFailureATryNotConfirmedOrAnOverdueOneStopsIt() {
        for (state in listOf(LaunchState.HOLD, LaunchState.SCRUBBED, LaunchState.FAILURE, LaunchState.TO_BE_CONFIRMED, LaunchState.UNKNOWN)) {
            assertNull(state.name, FlightTracker.view(launch(state = state), steps, at(-100)))
        }
        assertNull(FlightTracker.view(launch(overdue = true), steps, at(-100)))
    }

    @Test
    fun aTimeNotKnownToTheMinuteHasNoTracker() {
        assertNull(FlightTracker.view(launch(precision = "Hour"), steps, at(-100)))
        assertNull(FlightTracker.view(launch(precision = "Day", timeTbd = true), steps, at(-100)))
        assertNull(FlightTracker.view(launch(dateTbd = true), steps, at(-100)))
        assertTrue(FlightTracker.inWindow(launch(precision = "Minute"), at(-100)))
    }

    @Test
    fun fromT0TheClockRunsOnButLiftoffIsMarkedNotConfirmedUntilTheStateSaysInFlight() {
        assertFalse(FlightTracker.view(launch(), steps, at(-1))!!.liftoffNotConfirmed)
        assertTrue(FlightTracker.view(launch(), steps, at(0))!!.liftoffNotConfirmed)
        assertTrue(FlightTracker.view(launch(), steps, at(200))!!.liftoffNotConfirmed)
        assertFalse(FlightTracker.view(launch(state = LaunchState.IN_FLIGHT), steps, at(200))!!.liftoffNotConfirmed)
        assertFalse(FlightTracker.view(launch(state = LaunchState.SUCCESS), steps, at(200))!!.liftoffNotConfirmed)
    }

    @Test
    fun theWaitReadsMinutesAndSeconds() {
        assertEquals("4:12", trackerWait(Duration.ofSeconds(252)))
        assertEquals("0:05", trackerWait(Duration.ofSeconds(5)))
    }
}
