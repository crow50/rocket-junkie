package app.rocketjunkie.events

import app.rocketjunkie.alerts.LaunchUpdate
import app.rocketjunkie.alerts.StreamsOfLaunch
import app.rocketjunkie.alerts.SubjectKey
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchpage.ApiStream
import app.rocketjunkie.launchpage.LaunchDetailSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import org.json.JSONException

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

    /**
     * Reads an FCM data message about an Event in the format the backend publishes (docs/push.md; backend/test/fixtures/push/
     * event-update.json, which a test here reads too), as the same update the list makes. Every value is a string and ""
     * means not known. Null for a message that is not a readable Event update, which is then ignored.
     */
    fun fromDataMessage(data: Map<String, String>): LaunchUpdate? {
        if (data["type"] != TYPE) return null
        val date = data["date"]?.takeIf { it.isNotEmpty() }?.let {
            try {
                Instant.parse(it)
            } catch (e: DateTimeParseException) {
                return null
            }
        }
        val precision = data["datePrecision"]?.takeIf { it.isNotEmpty() }
        return LaunchUpdate(
            launchId = eventFollowKey(data["eventId"]?.takeIf { it.isNotEmpty() } ?: return null),
            name = data["name"] ?: return null,
            status = "Scheduled",
            targetTime = date,
            targetTimePrecision = precision,
            noun = data["eventType"]?.takeIf { it.isNotEmpty() } ?: "Event",
        )
    }

    const val TYPE = "event-update"

    /** What changed, as the backend lists it: `date`, `stream-live`, `stream-ended`. */
    fun changes(data: Map<String, String>): Set<String> = data["change"].orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
}

/** Reads an Event's Streams from the read API, for the Stream live and ended alerts (#116). Keyed by the follow key. */
class DetailStreamsOfEvent(
    private val source: LaunchDetailSource,
    private val clock: Clock = Clock.systemUTC(),
) : StreamsOfLaunch {
    override fun streamsOf(launchId: String): List<ApiStream>? {
        val event = SubjectKey.parse(launchId) as? SubjectKey.Event ?: return null
        val fetched = source.fetch(event.id, null) as? FetchResult.Fresh ?: return null
        return try {
            EventDetailJson.parse(fetched.body, clock.instant()).detail.streams
        } catch (e: JSONException) {
            null
        }
    }
}
