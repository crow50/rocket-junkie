package app.rocketjunkie.alerts

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: what the phone does when a data message about a Launch arrives. Observed through a fake
 * [AlertScheduler] (pending reminders and posted alerts) with a fixed clock. Expected times are
 * worked out by hand from the literals below.
 */
class LaunchAlertsTest {
    private val now = Instant.parse("2027-03-01T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val scheduler = FakeAlertScheduler()
    private val follows = FakeFollows("falcon-1")
    private val reminderPoints = listOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10))

    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock, reminderPoints)

    private fun update(
        id: String = "falcon-1",
        status: String = "Go for Launch",
        targetTime: String? = "2027-03-05T12:00:00Z",
        precision: String? = "Second",
    ) = LaunchUpdate(id, "Falcon 9 | Starlink 12-3", status, targetTime?.let(Instant::parse), precision)

    @Test
    fun followedLaunchGetsRemindersAtEachConfiguredPoint() {
        alerts.onUpdate(update())

        assertEquals(
            setOf(
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofHours(24), Instant.parse("2027-03-04T12:00:00Z")),
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofHours(1), Instant.parse("2027-03-05T11:00:00Z")),
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-05T11:50:00Z")),
            ),
            scheduler.pendingReminders("falcon-1"),
        )
    }

    @Test
    fun reminderPointsAlreadyPassedAreNotScheduled() {
        // Now is 2027-03-01T00:00Z; T-0 at 00:30 leaves only the 10 minute reminder ahead.
        alerts.onUpdate(update(targetTime = "2027-03-01T00:30:00Z"))

        assertEquals(
            setOf(Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-01T00:20:00Z"))),
            scheduler.pendingReminders("falcon-1"),
        )
    }

    @Test
    fun launchNotFollowedGetsNothing() {
        alerts.onUpdate(update(id = "electron-7"))
        alerts.onUpdate(update(id = "electron-7", status = "Scrubbed", targetTime = "2027-03-06T12:00:00Z"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("electron-7"))
        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun movedTargetTimeReschedulesRemindersAndAlertsOnce() {
        alerts.onUpdate(update(targetTime = "2027-03-05T12:00:00Z"))
        alerts.onUpdate(update(targetTime = "2027-03-06T15:30:00Z"))

        assertEquals(
            setOf(
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofHours(24), Instant.parse("2027-03-05T15:30:00Z")),
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofHours(1), Instant.parse("2027-03-06T14:30:00Z")),
                Reminder("falcon-1", "Falcon 9 | Starlink 12-3", Duration.ofMinutes(10), Instant.parse("2027-03-06T15:20:00Z")),
            ),
            scheduler.pendingReminders("falcon-1"),
        )
        assertEquals(
            listOf(
                TargetTimeChanged(
                    "falcon-1",
                    "Falcon 9 | Starlink 12-3",
                    from = Instant.parse("2027-03-05T12:00:00Z"),
                    to = Instant.parse("2027-03-06T15:30:00Z"),
                ),
            ),
            scheduler.posted,
        )
    }

    @Test
    fun statusChangeAlertsOnceEvenIfTheSameMessageArrivesAgain() {
        alerts.onUpdate(update(status = "To Be Confirmed"))
        alerts.onUpdate(update(status = "Go for Launch"))
        alerts.onUpdate(update(status = "Go for Launch"))

        assertEquals(
            listOf(StatusChanged("falcon-1", "Falcon 9 | Starlink 12-3", from = "To Be Confirmed", to = "Go for Launch")),
            scheduler.posted,
        )
    }

    @Test
    fun timeTbdLaunchGetsNothing() {
        alerts.onUpdate(update(precision = "Day", status = "To Be Confirmed"))
        alerts.onUpdate(update(precision = "Day", status = "Go for Launch", targetTime = "2027-03-06T00:00:00Z"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun dateTbdLaunchGetsNothing() {
        alerts.onUpdate(update(precision = "Month", status = "To Be Determined"))
        alerts.onUpdate(update(precision = "Month", status = "To Be Confirmed", targetTime = "2027-04-01T00:00:00Z"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun launchThatGainsAPreciseTimeStartsGettingRemindersWithoutAChangeAlert() {
        alerts.onUpdate(update(precision = "Day", targetTime = "2027-03-05T00:00:00Z"))
        alerts.onUpdate(update(precision = "Minute", targetTime = "2027-03-05T12:00:00Z"))

        assertEquals(
            setOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10)),
            scheduler.pendingReminders("falcon-1").map { it.lead }.toSet(),
        )
        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun launchThatLosesItsPreciseTimeHasItsRemindersCancelled() {
        alerts.onUpdate(update(precision = "Second"))
        alerts.onUpdate(update(precision = "Day", targetTime = "2027-03-07T00:00:00Z"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun scrubCancelsPendingRemindersAndAlertsOnce() {
        alerts.onUpdate(update(status = "Go for Launch"))
        alerts.onUpdate(update(status = "Scrubbed"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
        assertEquals(
            listOf(StatusChanged("falcon-1", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "Scrubbed")),
            scheduler.posted,
        )
    }

    @Test
    fun overdueCancelsPendingReminders() {
        alerts.onUpdate(update(status = "Go for Launch"))
        alerts.onUpdate(update(status = "Overdue"))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }
}
