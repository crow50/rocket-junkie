package app.rocketjunkie.alerts

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: what the phone does when it hears about a Launch, from a data message or the list it reads.
 * Observed through a fake [AlertScheduler] (the reminders asked for and the alerts posted). Expected
 * times are worked out by hand from the literals below.
 */
class LaunchAlertsTest {
    private val scheduler = FakeAlertScheduler()
    private val follows = FakeFollows("falcon-1")
    private val reminderPoints = listOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10))

    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { reminderPoints }

    private fun update(
        id: String = "falcon-1",
        status: String = "Go for Launch",
        targetTime: String? = "2027-03-05T12:00:00Z",
        precision: String? = "Second",
        overdue: Boolean = false,
        previous: String? = null,
    ) = LaunchUpdate(id, "Falcon 9 | Starlink 12-3", status, targetTime?.let(Instant::parse), precision, overdue, previous)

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
        alerts.onUpdate(update(overdue = true))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }

    @Test
    fun overdueIsOurOwnReadingSoItIsNotAnnounced() {
        alerts.onUpdate(update())
        alerts.onUpdate(update(overdue = true))
        alerts.onUpdate(update())

        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun aStatusChangeWhileOverdueIsStillAnnounced() {
        alerts.onUpdate(update())
        alerts.onUpdate(update(status = "On Hold", overdue = true))

        assertEquals(
            listOf(StatusChanged("falcon-1", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "On Hold")),
            scheduler.posted,
        )
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }

    /** The list shows only the latest try, so this is how a scrub with a new date arrives. */
    @Test
    fun aFollowedLaunchReplacedByItsNextTryIsAnnouncedAsScrubbedOnce() {
        val nextTry = update(id = "falcon-2", targetTime = "2027-03-06T12:00:00Z", previous = "falcon-1")
        alerts.sync(listOf(update()))
        alerts.sync(listOf(nextTry))
        alerts.sync(listOf(nextTry))

        assertEquals(
            listOf(StatusChanged("falcon-1", "Falcon 9 | Starlink 12-3", from = "Go for Launch", to = "Scrubbed")),
            scheduler.posted,
        )
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }

    @Test
    fun aScrubAlreadyAnnouncedIsNotAnnouncedAgainWhenTheNextTryAppears() {
        alerts.sync(listOf(update()))
        alerts.sync(listOf(update(status = "Scrubbed")))
        alerts.sync(listOf(update(id = "falcon-2", previous = "falcon-1")))

        assertEquals(1, scheduler.posted.size)
    }

    @Test
    fun syncingTheListSchedulesTheFollowedLaunchesOnIt() {
        alerts.sync(listOf(update(), update(id = "electron-7")))

        assertEquals(3, scheduler.pendingReminders("falcon-1").size)
        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("electron-7"))
    }

    @Test
    fun anUnfollowedLaunchLosesItsRemindersAtTheNextSync() {
        alerts.sync(listOf(update()))
        follows.ids -= "falcon-1"
        alerts.sync(listOf(update()))

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }

    @Test
    fun followingAgainDoesNotAnnounceWhatChangedInBetween() {
        alerts.sync(listOf(update()))
        follows.ids -= "falcon-1"
        alerts.sync(listOf(update()))
        follows.ids += "falcon-1"
        alerts.sync(listOf(update(targetTime = "2027-03-09T12:00:00Z")))

        assertEquals(emptyList<ChangeAlert>(), scheduler.posted)
    }

    @Test
    fun aLaunchThatLeavesTheListLosesItsRemindersAndAnnouncesItsNewTimeWhenItReturns() {
        alerts.sync(listOf(update()))
        alerts.sync(emptyList())

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))

        alerts.sync(listOf(update(targetTime = "2027-06-09T12:00:00Z")))

        assertEquals(1, scheduler.posted.size)
        assertEquals(3, scheduler.pendingReminders("falcon-1").size)
    }

    @Test
    fun rescheduleFromMemorySetsTheRemindersOfFollowedLaunchesFromWhatWasLastHeardWithoutAnnouncingAnything() {
        alerts.onUpdate(update())
        alerts.onUpdate(update(targetTime = "2027-03-06T15:30:00Z", status = "On Hold"))
        val announced = scheduler.posted.size
        scheduler.replaceReminders("falcon-1", emptySet()) // alarms lost, as when the permission is taken away

        alerts.rescheduleFromMemory()

        assertEquals(
            setOf(Instant.parse("2027-03-06T15:20:00Z")),
            scheduler.pendingReminders("falcon-1").filter { it.lead == Duration.ofMinutes(10) }.map { it.at }.toSet(),
        )
        assertEquals(announced, scheduler.posted.size)
    }

    @Test
    fun rescheduleFromMemoryLeavesAnUnfollowedLaunchAlone() {
        alerts.onUpdate(update())
        follows.ids -= "falcon-1"
        scheduler.replaceReminders("falcon-1", emptySet())

        alerts.rescheduleFromMemory()

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }
}
