package app.rocketjunkie.alerts

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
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

    // #103, from Starship Flight 16 on 21 Dec: LL2 created the try at 21:00:00Z, Minute, To Be Confirmed; SpaceX's real time followed.
    @Test
    fun aPlaceholderReplacedByARealTimeIsConfirmedNotMoved() {
        alerts.onUpdate(update(status = "To Be Confirmed", targetTime = "2027-03-05T21:00:00Z", precision = "Minute"))
        alerts.onUpdate(update(status = "Go for Launch", targetTime = "2027-03-05T21:01:35Z", precision = "Second"))

        assertEquals(
            listOf(
                TargetTimeChanged(
                    "falcon-1", "Falcon 9 | Starlink 12-3",
                    from = Instant.parse("2027-03-05T21:00:00Z"), to = Instant.parse("2027-03-05T21:01:35Z"), confirmed = true,
                ),
            ),
            scheduler.posted.filterIsInstance<TargetTimeChanged>(),
        )
    }

    @Test
    fun aMoveOfTwoMinutesStillAlertsAndAMoveUnderAMinuteDoesNotButTheRemindersFollowBoth() {
        alerts.onUpdate(update(targetTime = "2027-03-05T21:01:35Z"))
        alerts.onUpdate(update(targetTime = "2027-03-05T21:03:35Z"))
        assertEquals(1, scheduler.posted.filterIsInstance<TargetTimeChanged>().size)

        alerts.onUpdate(update(targetTime = "2027-03-05T21:03:55Z"))
        assertEquals(1, scheduler.posted.filterIsInstance<TargetTimeChanged>().size)
        // The 10 minute reminder is at the new second, though nothing was said.
        assertEquals(
            Instant.parse("2027-03-05T20:53:55Z"),
            scheduler.pendingReminders("falcon-1").first { it.lead == Duration.ofMinutes(10) }.at,
        )
    }

    @Test
    fun noTargetTimeAlertOnceTheLaunchHasLiftedOffOrIsOver() {
        alerts.onUpdate(update(status = "Go for Launch", targetTime = "2027-03-05T21:10:35Z"))
        // 21 Dec: the clock was corrected to the real T-0 four minutes after liftoff, and again by a second hours later.
        alerts.onUpdate(update(status = "Launch in Flight", targetTime = "2027-03-05T21:13:56Z"))
        alerts.onUpdate(update(status = "Payload Deployed", targetTime = "2027-03-05T21:13:57Z"))
        alerts.onUpdate(update(status = "Launch Successful", targetTime = "2027-03-05T21:16:00Z"))

        // The status alerts carry the news; there is no Target time alert beside them.
        assertEquals(emptyList<TargetTimeChanged>(), scheduler.posted.filterIsInstance<TargetTimeChanged>())
        assertEquals(3, scheduler.posted.filterIsInstance<StatusChanged>().size)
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

    /** A push is newer than the list read before it, so a later sync of that list must not undo it. */
    @Test
    fun aListOlderThanAPushDoesNotUndoIt() {
        val clock = MutableClockForAlerts(Instant.parse("2027-03-01T00:00:00Z"))
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { reminderPoints }
        val listReadAt = clock.instant()
        alerts.sync(listOf(update(targetTime = "2027-03-05T12:00:00Z")), asOf = listReadAt)
        clock.now = clock.now.plusSeconds(60)
        alerts.onPush(update(targetTime = "2027-03-06T15:30:00Z"))
        val announced = scheduler.posted.size

        // The same list again, as when the user follows something else.
        alerts.sync(listOf(update(targetTime = "2027-03-05T12:00:00Z")), asOf = listReadAt)

        assertEquals(announced, scheduler.posted.size)
        assertEquals(
            setOf(Instant.parse("2027-03-06T15:20:00Z")),
            scheduler.pendingReminders("falcon-1").filter { it.lead == Duration.ofMinutes(10) }.map { it.at }.toSet(),
        )
    }

    @Test
    fun aListReadAfterAPushIsTheNewerAndIsApplied() {
        val clock = MutableClockForAlerts(Instant.parse("2027-03-01T00:00:00Z"))
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { reminderPoints }
        alerts.sync(listOf(update(targetTime = "2027-03-05T12:00:00Z")), asOf = clock.instant())
        clock.now = clock.now.plusSeconds(60)
        alerts.onPush(update(targetTime = "2027-03-06T15:30:00Z"))
        clock.now = clock.now.plusSeconds(60)

        alerts.sync(listOf(update(targetTime = "2027-03-07T09:00:00Z")), asOf = clock.instant())

        assertEquals(
            setOf(Instant.parse("2027-03-07T08:50:00Z")),
            scheduler.pendingReminders("falcon-1").filter { it.lead == Duration.ofMinutes(10) }.map { it.at }.toSet(),
        )
    }

    /** A list only read from the saved copy is the best we have for a Launch never heard of, and nothing newer than a push for one that was. */
    @Test
    fun aSavedListOnlyFillsInLaunchesNeverHeardOfAndCancelsNothing() {
        alerts.onUpdate(update(targetTime = "2027-03-06T15:30:00Z"))
        val newer = scheduler.pendingReminders("falcon-1")
        follows.ids += "falcon-2"

        alerts.sync(
            listOf(update(targetTime = "2027-03-05T12:00:00Z"), update(id = "falcon-2", targetTime = "2027-03-08T12:00:00Z")),
            authoritative = false,
        )

        assertEquals(newer, scheduler.pendingReminders("falcon-1"))
        assertEquals(3, scheduler.pendingReminders("falcon-2").size)

        alerts.sync(emptyList(), authoritative = false)

        assertEquals(newer, scheduler.pendingReminders("falcon-1"))
    }

    @Test
    fun aSavedListStillCancelsWhatTheUserUnfollowed() {
        alerts.sync(listOf(update()))
        follows.ids -= "falcon-1"

        alerts.sync(listOf(update()), authoritative = false)

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("falcon-1"))
    }
}

/** A clock a test can move. */
class MutableClockForAlerts(var now: Instant) : java.time.Clock() {
    override fun getZone(): java.time.ZoneId = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): java.time.Clock = this
    override fun instant(): Instant = now
}
