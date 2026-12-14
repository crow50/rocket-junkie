package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

/** Seam: the grouping and row-state rules of the list screen, against the synthetic fixtures. */
@RunWith(RobolectricTestRunner::class)
class LaunchTimingTest {
    private val launches = parsedFixture().launches
    private val recentFor = Duration.ofHours(24)

    private fun rows(now: Instant = NOW, list: List<ApiLaunch> = launches) = LaunchTiming.rows(list, now, recentFor)
    private fun row(id: String, now: Instant = NOW) = rows(now).single { it.launch.id == id }
    private fun ids(group: LaunchGroup) = rows().filter { it.group == group }.map { it.launch.id }

    @Test
    fun launchesLandInTheRightGroupInOrder() {
        // Next up: dated and Time TBD Launches by time, soonest first; an Overdue one stays in its place.
        assertEquals(listOf("15", "14", "8", "16", "13", "1", "2", "12", "3", "4", "5"), ids(LaunchGroup.NEXT_UP))
        assertEquals(listOf("7", "6"), ids(LaunchGroup.DATE_TBD))
        assertEquals("Recent, newest first", listOf("9", "11", "10"), ids(LaunchGroup.RECENT))
        assertEquals(
            "groups in order",
            listOf(LaunchGroup.NEXT_UP, LaunchGroup.DATE_TBD, LaunchGroup.RECENT),
            rows().map { it.group }.distinct(),
        )
    }

    @Test
    fun aFinishedLaunchOlderThanTheRecentPeriodIsNotListed() {
        assertFalse(rows().any { it.launch.id == "17" })
        val longer = LaunchTiming.rows(launches, NOW, Duration.ofDays(30))
        assertTrue(longer.any { it.launch.id == "17" })
    }

    @Test
    fun aScrubbedTryIsRecentAndItsNextTryIsNextUp() {
        assertEquals(LaunchGroup.RECENT, row("11").group)
        assertEquals(LaunchGroup.NEXT_UP, row("12").group)
    }

    @Test
    fun aDatedGoLaunchCountsDown() {
        val timing = row("1").timing as RowTiming.Countdown
        assertEquals(Duration.ofHours(3), timing.remaining)
    }

    @Test
    fun aHeldLaunchShowsItsTargetTimeAndNoCountdown() {
        assertEquals(RowTiming.TargetTime(Instant.parse("2026-12-15T03:00:00Z")), row("2").timing)
        assertEquals(LaunchState.HOLD, row("2").launch.state)
    }

    @Test
    fun inFlightAndFinishedLaunchesShowTheirStatusAndNoCountdown() {
        for (id in listOf("8", "9", "10", "11")) assertEquals(id, RowTiming.StatusOnly, row(id).timing)
    }

    @Test
    fun anUnknownStatusKeepsItsRawNameAndCountsDownWhenDatedAndInTheFuture() {
        val r = row("13")
        assertEquals(LaunchState.UNKNOWN, r.launch.state)
        assertEquals("Payload Spinning Up", r.launch.status)
        assertEquals(RowTiming.Countdown(Duration.ofHours(2), Instant.parse("2026-12-14T14:00:00Z")), r.timing)
    }

    @Test
    fun dayMorningAndAfternoonAreNextUpWithTheDayAndNoCountdown() {
        for ((id, day) in mapOf("3" to "2026-12-20", "4" to "2026-12-21", "5" to "2026-12-22")) {
            val r = row(id)
            assertEquals(LaunchGroup.NEXT_UP, r.group)
            assertEquals(RowTiming.TimeTbd(Instant.parse("${day}T00:00:00Z")), r.timing)
        }
    }

    @Test
    fun monthAndUnrecognisedPrecisionAreDateTbd() {
        for (id in listOf("6", "7")) {
            assertEquals(LaunchGroup.DATE_TBD, row(id).group)
            assertTrue(row(id).timing is RowTiming.DateTbd)
        }
    }

    @Test
    fun aDateTbdOrTimeTbdLaunchNeverShowsACountdownAtAnyTime() {
        var now = Instant.parse("2026-12-01T00:00:00Z")
        while (now < Instant.parse("2027-06-01T00:00:00Z")) {
            for (id in listOf("3", "4", "5", "6", "7")) {
                assertFalse("$id at $now", row(id, now).timing is RowTiming.Countdown)
            }
            now = now.plus(Duration.ofHours(5))
        }
    }

    @Test
    fun anOverdueLaunchShowsOverdueInItsSortedPlace() {
        assertEquals(RowTiming.Overdue, row("14").timing)
        assertEquals("flag from the API", RowTiming.Overdue, row("15").timing)
        val nextUp = ids(LaunchGroup.NEXT_UP)
        assertTrue(nextUp.indexOf("15") < nextUp.indexOf("14") && nextUp.indexOf("14") < nextUp.indexOf("8"))
    }

    @Test
    fun whenThePhonesClockPassesTheTargetBeforeARefreshItSaysAwaitingUpdate() {
        assertTrue(row("16", NOW).timing is RowTiming.Countdown)
        assertEquals(RowTiming.AwaitingUpdate, row("16", Instant.parse("2026-12-14T12:30:00Z")).timing)
        assertEquals(RowTiming.AwaitingUpdate, row("16", Instant.parse("2026-12-14T13:45:00Z")).timing)
    }

    @Test
    fun noRowEverShowsANegativeOrZeroCountdown() {
        var now = Instant.parse("2026-12-14T08:00:00Z")
        while (now < Instant.parse("2026-12-17T00:00:00Z")) {
            for (r in rows(now)) {
                val t = r.timing
                if (t is RowTiming.Countdown) assertTrue("${r.launch.id} at $now", t.remaining > Duration.ZERO)
            }
            now = now.plus(Duration.ofMinutes(7))
        }
    }

    @Test
    fun aTimeTbdLaunchIsOnlyOverdueOnceItsWholeDayHasPassed() {
        assertEquals(RowTiming.TimeTbd(Instant.parse("2026-12-20T00:00:00Z")), row("3", Instant.parse("2026-12-20T18:00:00Z")).timing)
        assertEquals(RowTiming.Overdue, row("3", Instant.parse("2026-12-21T00:00:00Z")).timing)
    }

    @Test
    fun aHeldLaunchPastItsTargetStillShowsNoCountdown() {
        val held = launches.single { it.id == "2" }
        val pastTarget = Instant.parse("2026-12-15T04:00:00Z")
        assertEquals(RowTiming.TargetTime(held.targetTime!!), LaunchTiming.timing(held, pastTarget))
    }
}
