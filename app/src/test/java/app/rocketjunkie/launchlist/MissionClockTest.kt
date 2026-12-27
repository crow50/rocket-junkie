package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.TimelineStep
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #198: the T+ clock and the wheel of planned steps for a Launch in flight with no stream. The steps are in the shape of Flight 16's plan. */
class MissionClockTest {
    private val t0 = Instant.parse("2026-12-21T21:13:56Z")
    private val steps = listOf(
        TimelineStep(-600, "Propellant load complete", null),
        TimelineStep(0, "Liftoff", null),
        TimelineStep(62, "Max Q", null),
        TimelineStep(145, "Boostback burn", null),
        TimelineStep(160, "Hot staging", null),
        TimelineStep(389, "Booster landing", null),
        TimelineStep(540, "Ship engine cutoff", null),
        TimelineStep(2_800, "Starlink deploy", null),
    )

    private fun launch(state: LaunchState = LaunchState.IN_FLIGHT, liveStreamId: String? = null, precision: String? = "Second", timeTbd: Boolean = false) = ApiLaunch(
        id = "46", name = "Starship Flight 16", status = "Launch in Flight", targetTime = t0, targetTimePrecision = precision, dateTbd = false,
        timeTbd = timeTbd, windowEnd = null, rocket = null, padName = null, state = state, overdue = false, liveStreamId = liveStreamId,
    )

    private fun at(seconds: Long) = t0.plusSeconds(seconds)

    @Test
    fun theClockCountsFromTheTargetTime() {
        assertEquals(Duration.ofSeconds(252), MissionClock.view(launch(), steps, at(252))!!.elapsed)
        // A phone clock a little behind starts at T+0 instead of going negative.
        assertEquals(Duration.ZERO, MissionClock.view(launch(), steps, at(-30))!!.elapsed)
    }

    @Test
    fun theWheelHasTheStepBeforeTheCurrentOneTheCurrentOneAndTheNextFour() {
        val rows = MissionClock.view(launch(), steps, at(150))!!.rows

        assertEquals(listOf("Liftoff", "Max Q", "Boostback burn", "Hot staging", "Booster landing", "Ship engine cutoff", "Starlink deploy").drop(1), rows.map { it.step.name })
        assertEquals(listOf(WheelState.PASSED, WheelState.CURRENT, WheelState.NEXT, WheelState.LATER, WheelState.LATER, WheelState.LATER), rows.map { it.state })
        assertEquals(Duration.ofSeconds(10), rows.first { it.state == WheelState.NEXT }.wait)
    }

    @Test
    fun theWheelRollsOnAsTheClockPassesEachStep() {
        val a = MissionClock.view(launch(), steps, at(159))!!.rows
        val b = MissionClock.view(launch(), steps, at(160))!!.rows
        assertEquals("Boostback burn", a.first { it.state == WheelState.CURRENT }.step.name)
        assertEquals("Hot staging", b.first { it.state == WheelState.CURRENT }.step.name)
        assertEquals("Boostback burn", b.first { it.state == WheelState.PASSED }.step.name)
    }

    @Test
    fun beforeTheFirstStepAfterLiftoffNothingIsCurrentAndAfterTheLastNothingIsNext() {
        val first = MissionClock.view(launch(), steps.filter { it.offsetSeconds >= 60 }, at(10))!!.rows
        assertEquals(listOf(WheelState.NEXT, WheelState.LATER, WheelState.LATER, WheelState.LATER), first.map { it.state })

        val last = MissionClock.view(launch(), steps, at(3_000))!!.rows
        assertEquals("Starlink deploy", last.last().step.name)
        assertEquals(WheelState.CURRENT, last.last().state)
        assertTrue(last.none { it.state == WheelState.NEXT })
    }

    @Test
    fun stepsBeforeLiftoffAreLeftOutAndTheOrderOfTheListDoesNotMatter() {
        val rows = MissionClock.view(launch(), steps.reversed(), at(30))!!.rows
        assertTrue(rows.none { it.step.offsetSeconds < 0 })
        assertEquals("Liftoff", rows.first { it.state == WheelState.CURRENT }.step.name)
    }

    @Test
    fun withNoTimelineItIsTheClockAloneAndSaysThePlanIsMissing() {
        for (none in listOf(null, emptyList(), steps.filter { it.offsetSeconds < 0 })) {
            val view = MissionClock.view(launch(), none, at(100))!!
            assertEquals(emptyList<WheelRow>(), view.rows)
            assertFalse(view.plan)
        }
    }

    @Test
    fun itAppliesOnlyToALaunchInFlightWithNoLiveStreamAndATimeKnownToTheMinute() {
        assertNull(MissionClock.view(launch(state = LaunchState.GO), steps, at(100)))
        assertNull(MissionClock.view(launch(state = LaunchState.SUCCESS), steps, at(100)))
        assertNull(MissionClock.view(launch(state = LaunchState.SCRUBBED), steps, at(100)))
        assertNull(MissionClock.view(launch(liveStreamId = "1"), steps, at(100)))
        assertNull(MissionClock.view(launch(precision = "Hour"), steps, at(100)))
        assertNull(MissionClock.view(launch(timeTbd = true), steps, at(100)))
        assertTrue(MissionClock.applies(launch(precision = "Minute"), at(100)))
    }

    // #199: the dot on the ascent sketch.
    @Test
    fun theDotMovesWithTheClockOverTheTimeOfTheLastPlannedAscentStepAndRestsAtTheEnd() {
        // The last step in the first quarter hour is "Ship engine cutoff" at T+540.
        assertEquals(0f, MissionClock.view(launch(), steps, at(0))!!.arc!!, 0.0001f)
        assertEquals(0.5f, MissionClock.view(launch(), steps, at(270))!!.arc!!, 0.0001f)
        assertEquals(1f, MissionClock.view(launch(), steps, at(540))!!.arc!!, 0.0001f)
        assertEquals(1f, MissionClock.view(launch(), steps, at(3_000))!!.arc!!, 0.0001f)
    }

    @Test
    fun aStepBeyondTheFirstQuarterHourDoesNotStretchTheSketch() {
        val onlyLate = listOf(TimelineStep(0, "Liftoff", null), TimelineStep(2_800, "Starlink deploy", null))
        assertNull(MissionClock.view(launch(), onlyLate, at(100))!!.arc)
    }

    @Test
    fun withNoPlanThereIsNoSketch() {
        assertNull(MissionClock.view(launch(), null, at(100))!!.arc)
        assertNull(MissionClock.view(launch(), emptyList(), at(100))!!.arc)
    }

    @Test
    fun theSketchGoesUpFromTheBottomLeftToTheTopRightAndNeverBackwards() {
        val start = ascentPoint(0f)
        val end = ascentPoint(1f)
        assertEquals(0f, start.first, 0.0001f)
        assertEquals(1f, start.second, 0.0001f)
        assertEquals(1f, end.first, 0.0001f)
        assertTrue(end.second < 0.2f)
        var previous = start
        for (i in 1..20) {
            val p = ascentPoint(i / 20f)
            assertTrue("x only grows", p.first >= previous.first)
            assertTrue("y only rises", p.second <= previous.second)
            previous = p
        }
    }
}
