package app.rocketjunkie.alerts

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

/** What a data message says about a Launch, as the backend publishes it. */
data class LaunchUpdate(
    val launchId: String,
    val name: String,
    /** Status as Launch Library 2 gives it (ADR-0005), or a Derived one such as "Scrubbed". */
    val status: String,
    val targetTime: Instant?,
    /** Target time precision as Launch Library 2 gives it, for example "Second" or "Day". */
    val targetTimePrecision: String?,
) {
    companion object {
        /**
         * Reads an FCM data message about a Launch. PROVISIONAL: the keys are a proposal until the
         * backend's publisher (#17) settles the format. Returns null for a message that is not a
         * readable Launch update, which is then ignored.
         */
        fun fromDataMessage(data: Map<String, String>): LaunchUpdate? {
            val targetTime = data["targetTime"]?.let {
                try {
                    Instant.parse(it)
                } catch (e: DateTimeParseException) {
                    return null
                }
            }
            return LaunchUpdate(
                launchId = data["launchId"] ?: return null,
                name = data["name"] ?: return null,
                status = data["status"] ?: return null,
                targetTime = targetTime,
                targetTimePrecision = data["targetTimePrecision"],
            )
        }
    }
}

/** A T-minus reminder: [lead] before the Target time, shown at [at]. */
data class Reminder(val launchId: String, val launchName: String, val lead: Duration, val at: Instant)

/** An alert shown at once because something about a followed Launch changed. */
sealed interface ChangeAlert {
    val launchId: String
    val launchName: String
}

data class TargetTimeChanged(
    override val launchId: String,
    override val launchName: String,
    val from: Instant,
    val to: Instant,
) : ChangeAlert

data class StatusChanged(
    override val launchId: String,
    override val launchName: String,
    val from: String,
    val to: String,
) : ChangeAlert

/** The last update seen for each Launch, kept across process restarts so changes can be told apart from repeats. */
interface LaunchMemory {
    fun lastKnown(launchId: String): LaunchUpdate?

    fun remember(update: LaunchUpdate)
}

/** Whether the user follows a Launch. Supplied by Follow (#18). */
fun interface Follows {
    fun isFollowed(launchId: String): Boolean
}

/** Puts alerts on the phone. Quiet hours and reboot/Doze survival (#39) live behind this. */
interface AlertScheduler {
    /** Make [reminders] the only pending reminders for the Launch. An empty set cancels them all. */
    fun replaceReminders(launchId: String, reminders: Set<Reminder>)

    fun post(alert: ChangeAlert)
}

/** Turns data messages about Launches into reminders and change alerts for the ones the user follows. */
class LaunchAlerts(
    private val follows: Follows,
    private val scheduler: AlertScheduler,
    private val memory: LaunchMemory,
    private val clock: Clock,
    private val reminderPoints: List<Duration>,
) {
    fun onUpdate(update: LaunchUpdate) {
        if (!follows.isFollowed(update.launchId)) return
        // Changes are only news if the Launch was already getting alerts before this update.
        val previous = memory.lastKnown(update.launchId)?.takeIf { it.hasPreciseTime() }
        memory.remember(update)
        if (!update.hasPreciseTime()) {
            scheduler.replaceReminders(update.launchId, emptySet())
            return
        }
        val target = update.targetTime!!
        if (previous != null && previous.status != update.status) {
            scheduler.post(StatusChanged(update.launchId, update.name, previous.status, update.status))
        }
        if (previous != null && previous.targetTime != target) {
            scheduler.post(TargetTimeChanged(update.launchId, update.name, previous.targetTime!!, target))
        }
        if (update.status in ENDED) {
            scheduler.replaceReminders(update.launchId, emptySet())
            return
        }
        scheduler.replaceReminders(
            update.launchId,
            reminderPoints
                .map { Reminder(update.launchId, update.name, it, target - it) }
                .filter { it.at.isAfter(clock.instant()) }
                .toSet(),
        )
    }
}

/** Statuses after which this try will not lift off as planned, so its reminders are void. */
private val ENDED = setOf("Scrubbed", "Overdue")

/**
 * Precisions finer than a day. A coarser one is Date TBD or Time TBD; so is an unseen value, which
 * must pass through without being taken as precise (ADR-0005).
 */
private val PRECISE = setOf("Second", "Minute", "Hour")

private fun LaunchUpdate.hasPreciseTime() = targetTime != null && targetTimePrecision in PRECISE
