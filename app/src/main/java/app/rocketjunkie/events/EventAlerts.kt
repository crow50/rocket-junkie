package app.rocketjunkie.events

import app.rocketjunkie.alerts.LaunchUpdate
import java.time.Duration

/**
 * What an Event looks like to the alert machinery (#116): the same [LaunchUpdate] a Launch makes, keyed by the Event's
 * follow key so reminders, change detection and the notification's tap all work as they do for a Launch. An Event has no
 * status, so its status never changes; its date plays the Target time, and one that is Date or Time TBD gets no reminders.
 */
object EventAlerts {
    /** Reminders for an Event, 1 h and 10 min before it starts (#116); a Launch's are the user's own setting. */
    val REMINDER_POINTS: List<Duration> = listOf(Duration.ofHours(1), Duration.ofMinutes(10))

    fun updateOf(event: ApiEvent): LaunchUpdate {
        val known = !event.dateTbd && !event.timeTbd && event.date != null
        return LaunchUpdate(
            launchId = eventFollowKey(event.id),
            name = event.name,
            status = "Scheduled",
            targetTime = event.date.takeIf { known },
            targetTimePrecision = event.datePrecision.takeIf { known },
            noun = event.typeName ?: "Event",
        )
    }
}
