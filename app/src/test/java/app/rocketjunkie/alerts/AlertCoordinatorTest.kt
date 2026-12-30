package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.events.EventAlerts
import app.rocketjunkie.launchlist.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Seam: [AlertCoordinator] wires one [NotificationAlertScheduler] and one [QuietHoursGate] across
 * Launch alerts, Event alerts, and live-Stream alerts, and rearms everything in one call (#219).
 */
@RunWith(RobolectricTestRunner::class)
class AlertCoordinatorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val newYork = ZoneId.of("America/New_York")
    // 23:30 EST in January: inside the default 22:00-07:00 quiet window.
    private val night = Instant.parse("2027-01-15T04:30:00Z")
    private val clock = MutableClock(night)

    private fun gate(visibleIds: Set<String> = emptySet()) = QuietHoursGate(
        object : QuietHoursStore {
            override fun settings() = QuietHoursSettings()
            override fun save(settings: QuietHoursSettings) {}
        },
        { newYork },
    ) { it in visibleIds }

    @Test
    fun subjectKeyDistinguishesLaunchesAndEventsCleanly() {
        assertEquals(SubjectKey.Launch("l-42"), SubjectKey.parse("l-42"))
        assertEquals("l-42", SubjectKey.Launch("l-42").wireKey)
        assertEquals(SubjectKey.Event("7"), SubjectKey.parse("event:7"))
        assertEquals("event:7", SubjectKey.Event("7").wireKey)
    }

    @Test
    fun quietHoursGateWiredThroughCoordinatorDropsLiveStreamAlertsAndDoesNotAlertWhenTheyEndLater() {
        val quietGate = gate()
        val scheduler = NotificationAlertScheduler(context, newYork, clock, FakeExactAlarmSetup(allowed = true), quietGate)
        val follows = FakeFollows("7", "event:12")
        val launchStreams = FakeStreams().apply { byLaunch["7"] = listOf(apiStream("s1", live = true)) }
        val eventStreams = FakeStreams().apply { byLaunch["event:12"] = listOf(apiStream("es1", live = true)) }
        val ledger = InMemoryStreamLedger()
        val launchAlerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { listOf(Duration.ofMinutes(10)) }
        val eventAlerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { EventAlerts.REMINDER_POINTS }
        val streamAlerts = StreamAlerts(follows, launchStreams, ledger, scheduler, quiet = quietGate, clock = clock)
        val eventStreamAlerts = StreamAlerts(follows, eventStreams, ledger, scheduler, quiet = quietGate, clock = clock)
        val coordinator = AlertCoordinator(
            scheduler, launchAlerts, eventAlerts, streamAlerts, eventStreamAlerts,
            PushMessages(launchAlerts, streamAlerts, eventAlerts, eventStreamAlerts),
        )

        // Both Launch and Event streams go live inside quiet hours: dropped, never held until 07:00.
        coordinator.streamAlerts.onStreamChange("7", "Falcon 9")
        coordinator.eventStreamAlerts.onStreamChange("event:12", "US EVA-103")
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())

        // After quiet hours end (08:00 EST), the same streams ending must not alert because they were never announced live.
        clock.now = Instant.parse("2027-01-15T13:00:00Z")
        launchStreams.byLaunch["7"] = listOf(apiStream("s1", live = false))
        eventStreams.byLaunch["event:12"] = listOf(apiStream("es1", live = false))
        coordinator.streamAlerts.onStreamChange("7", "Falcon 9")
        coordinator.eventStreamAlerts.onStreamChange("event:12", "US EVA-103")
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun rearmAllReschedulesLaunchRemindersEventRemindersAndHeldAlerts() {
        val quietGate = gate()
        val scheduler = NotificationAlertScheduler(context, newYork, clock, FakeExactAlarmSetup(allowed = true), quietGate)
        val follows = FakeFollows("l-1", "event:7")
        val launchAlerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { listOf(Duration.ofMinutes(10)) }
        val eventAlerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory(), clock) { listOf(Duration.ofHours(1)) }
        val streamAlerts = StreamAlerts(follows, FakeStreams(), InMemoryStreamLedger(), scheduler, quiet = quietGate, clock = clock)
        val coordinator = AlertCoordinator(
            scheduler, launchAlerts, eventAlerts, streamAlerts, streamAlerts,
            PushMessages(launchAlerts, streamAlerts, eventAlerts, streamAlerts),
        )

        // Schedule a Launch reminder, an Event reminder, and a held quiet-hours StatusChanged alert.
        launchAlerts.onUpdate(LaunchUpdate("l-1", "Falcon 9", "Go for Launch", night.plus(Duration.ofHours(10)), "Minute"))
        eventAlerts.onUpdate(LaunchUpdate("event:7", "US EVA-103", "Scheduled", night.plus(Duration.ofHours(12)), "Minute", noun = "Spacewalk"))
        scheduler.post(StatusChanged("l-1", "Falcon 9", from = "Go for Launch", to = "On Hold"))
        assertEquals(3, shadowOf(alarms).scheduledAlarms.size)

        // Simulate a reboot / permission reset clearing every alarm.
        shadowOf(alarms).scheduledAlarms.forEach { alarms.cancel(it.operation!!) }
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())

        coordinator.rearmAll()

        assertEquals(3, shadowOf(alarms).scheduledAlarms.size)
    }
}
