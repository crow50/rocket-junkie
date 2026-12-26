package app.rocketjunkie.events

import app.rocketjunkie.alerts.FakeAlertScheduler
import app.rocketjunkie.alerts.FakeFollows
import app.rocketjunkie.alerts.InMemoryLaunchMemory
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.TargetTimeChanged
import app.rocketjunkie.launchlist.NOW
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seam: what following an Event does to the alerts (#116): reminders 1 h and 10 min before, none for a date that is
 * not precise to the hour, and an alert when the date moves. Observed through the same fakes as the Launch alerts.
 */
class EventAlertsTest {
    private val follows = FakeFollows()
    private val scheduler = FakeAlertScheduler()
    private val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), Clock.fixed(NOW, ZoneOffset.UTC)) { EventAlerts.REMINDER_POINTS }

    private fun event(
        id: String = "7",
        date: Instant? = NOW.plus(Duration.ofHours(5)),
        precision: String? = "Minute",
        dateTbd: Boolean = false,
        timeTbd: Boolean = false,
        type: String? = "Spacewalk",
    ) = ApiEvent(id, "US EVA-103", type, EventGroup.ALWAYS, date, precision, dateTbd, timeTbd, Duration.ofHours(6), "ISS", false, emptyList(), emptyList())

    private fun sync(vararg events: ApiEvent) = alerts.sync(events.map(EventAlerts::updateOf))

    @Test
    fun aFollowedEventGetsRemindersAnHourAndTenMinutesBeforeNamingItsType() {
        follows.ids += eventFollowKey("7")
        sync(event())

        val reminders = scheduler.pendingReminders("event:7").sortedBy { it.at }
        assertEquals(listOf(NOW.plus(Duration.ofHours(4)), NOW.plus(Duration.ofHours(5)).minus(Duration.ofMinutes(10))), reminders.map { it.at })
        assertEquals(listOf(Duration.ofHours(1), Duration.ofMinutes(10)), reminders.map { it.lead })
        assertTrue(reminders.all { it.noun == "Spacewalk" && it.launchName == "US EVA-103" })
    }

    @Test
    fun anEventNobodyFollowsGetsNone() {
        sync(event())
        assertTrue(scheduler.pendingReminders("event:7").isEmpty())
    }

    @Test
    fun noRemindersForADateOrTimeTbdOrADateOnlyToTheDay() {
        follows.ids += eventFollowKey("7")
        sync(event(precision = "Day"))
        assertTrue(scheduler.pendingReminders("event:7").isEmpty())
        sync(event(timeTbd = true))
        assertTrue(scheduler.pendingReminders("event:7").isEmpty())
        sync(event(date = null, precision = null, dateTbd = true))
        assertTrue(scheduler.pendingReminders("event:7").isEmpty())
    }

    @Test
    fun anEventThatHasStartedOnlyHasRemindersInThePastWhichTheSchedulerDoesNotSet() {
        follows.ids += eventFollowKey("7")
        sync(event(date = NOW.minus(Duration.ofMinutes(5))))
        // Handed over like a Launch's, and dropped by the scheduler for being past (NotificationAlertSchedulerTest).
        assertTrue(scheduler.pendingReminders("event:7").none { it.at.isAfter(NOW) })
    }

    @Test
    fun aMovedDateIsAnnouncedAndTheRemindersMoveWithIt() {
        follows.ids += eventFollowKey("7")
        sync(event())
        val later = NOW.plus(Duration.ofHours(8))
        sync(event(date = later))

        val moved = scheduler.posted.single() as TargetTimeChanged
        assertEquals(NOW.plus(Duration.ofHours(5)), moved.from)
        assertEquals(later, moved.to)
        assertEquals("Spacewalk", moved.noun)
        assertEquals(later.minus(Duration.ofMinutes(10)), scheduler.pendingReminders("event:7").maxOf { it.at })
    }

    @Test
    fun unfollowingCancelsTheReminders() {
        follows.ids += eventFollowKey("7")
        sync(event())
        follows.ids.clear()
        sync(event())
        assertTrue(scheduler.pendingReminders("event:7").isEmpty())
    }
}
