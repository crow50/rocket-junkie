package app.rocketjunkie.alerts

import app.rocketjunkie.events.DetailStreamsOfEvent
import app.rocketjunkie.events.EventAlerts
import app.rocketjunkie.launchlist.LaunchListSettingsStore
import app.rocketjunkie.launchpage.LaunchDetailSource
import java.time.Duration

/**
 * Single owner of the phone's alert pipeline: Launch and Event reminders, change alerts, live-Stream
 * alerts, quiet-hours delivery, and restart/permission recovery (#19, #39, #116, #219).
 *
 * One [NotificationAlertScheduler] and one [QuietHoursGate] are shared across every alert path so
 * live-Stream alerts follow the same quiet-hours rule (dropped, never held until morning) and boot or
 * exact-alarm recovery rearms every pending reminder and held alert from one place.
 */
class AlertCoordinator(
    val scheduler: NotificationAlertScheduler,
    val launchAlerts: LaunchAlerts,
    val eventAlerts: LaunchAlerts,
    val streamAlerts: StreamAlerts,
    val eventStreamAlerts: StreamAlerts,
    val pushMessages: PushMessages,
) {
    /** Rearms Launch reminders, Event reminders, and any alerts held for quiet hours. */
    fun rearmAll() {
        launchAlerts.rescheduleFromMemory()
        eventAlerts.rescheduleFromMemory()
        scheduler.rearmHeld()
    }

    fun showReminder(launchId: String, launchName: String, lead: Duration, dueAt: Long = 0, noun: String? = null) {
        scheduler.showReminder(launchId, launchName, lead, dueAt, noun)
    }

    fun showHeld(key: String) {
        scheduler.showHeld(key)
    }

    companion object {
        fun create(
            context: android.content.Context,
            follows: Follows,
            launchStreams: LaunchDetailSource,
            eventStreams: LaunchDetailSource,
            exactAlarms: ExactAlarmSetup,
            quietHours: QuietHoursGate,
            settings: LaunchListSettingsStore,
            onPushReceived: () -> Unit,
        ): AlertCoordinator {
            val scheduler = NotificationAlertScheduler(context, exactAlarms = exactAlarms, quietHours = quietHours)
            val launchAlerts = LaunchAlerts(follows, scheduler, SharedPreferencesLaunchMemory(context)) {
                settings.settings().reminderPoints
            }
            val eventAlerts = LaunchAlerts(follows, scheduler, SharedPreferencesLaunchMemory(context, "event_memory")) {
                EventAlerts.REMINDER_POINTS
            }
            val ledger = SharedPreferencesStreamLedger(context)
            // Quiet hours drop live-Stream alerts rather than holding them until morning (#19, #39, #219).
            val streamAlerts = StreamAlerts(follows, DetailStreamsOfLaunch(launchStreams), ledger, scheduler, quiet = quietHours)
            val eventStreamAlerts = StreamAlerts(follows, DetailStreamsOfEvent(eventStreams), ledger, scheduler, quiet = quietHours)
            val pushMessages = PushMessages(launchAlerts, streamAlerts, eventAlerts, eventStreamAlerts, onPushReceived)
            return AlertCoordinator(scheduler, launchAlerts, eventAlerts, streamAlerts, eventStreamAlerts, pushMessages)
        }
    }
}
