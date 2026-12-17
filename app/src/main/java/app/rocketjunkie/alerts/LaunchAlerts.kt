package app.rocketjunkie.alerts

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

/** What a data message, or the list the app reads, says about a Launch. */
data class LaunchUpdate(
    val launchId: String,
    val name: String,
    /** Status as Launch Library 2 gives it (ADR-0005), or a Derived one such as "Scrubbed". */
    val status: String,
    val targetTime: Instant?,
    /** Target time precision as Launch Library 2 gives it, for example "Second" or "Day". */
    val targetTimePrecision: String?,
    /** Our own reading that the Target time and window passed with no news. */
    val overdue: Boolean = false,
    /** The id of the scrubbed try this one follows, if any. */
    val previousLaunchId: String? = null,
) {
    companion object {
        /** The same from a Launch on the list. A scrub is Derived, and takes the status's place. */
        fun of(launch: ApiLaunch) = LaunchUpdate(
            launchId = launch.id,
            name = launch.name,
            status = if (launch.state == LaunchState.SCRUBBED) SCRUBBED else launch.status ?: "Unknown",
            targetTime = launch.targetTime,
            targetTimePrecision = launch.targetTimePrecision.takeUnless { launch.dateTbd || launch.timeTbd },
            overdue = launch.overdue,
            previousLaunchId = launch.previousLaunchId,
        )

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
                overdue = data["overdue"] == "true",
                previousLaunchId = data["previousLaunchId"],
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

    /** The Launches with an update remembered, which are those that may have reminders pending. */
    fun rememberedIds(): Set<String>

    fun forget(launchId: String)
}

/** Whether the user follows a Launch. Supplied by Follow (#18). */
fun interface Follows {
    fun isFollowed(launchId: String): Boolean
}

/** Puts alerts on the phone. Quiet hours and reboot/Doze survival (#39) live behind this. */
interface AlertScheduler {
    /**
     * Make [reminders] the Launch's only reminders. An empty set cancels them all. One whose time has
     * passed is not set, but if it was already pending for that time it is left to be delivered.
     */
    fun replaceReminders(launchId: String, reminders: Set<Reminder>)

    fun post(alert: ChangeAlert)
}

/** Turns what is heard about Launches into reminders and change alerts for the ones the user follows. */
class LaunchAlerts(
    private val follows: Follows,
    private val scheduler: AlertScheduler,
    private val memory: LaunchMemory,
    private val reminderPoints: () -> List<Duration>,
) {
    /**
     * Brings alerts up to date with [listed], the whole list the app has just read, and with what is
     * followed now. A remembered Launch that is no longer followed, or no longer listed, loses its
     * reminders; one still followed is remembered, so its new Target time is news if it returns.
     * One replaced by its next try was scrubbed, which is announced. Its Follow does not carry over.
     */
    @Synchronized
    fun sync(listed: List<LaunchUpdate>) {
        listed.forEach(::onUpdate)
        val listedIds = listed.mapTo(HashSet()) { it.launchId }
        val replacedIds = listed.mapNotNullTo(HashSet()) { it.previousLaunchId }
        for (id in memory.rememberedIds()) {
            val followed = follows.isFollowed(id)
            if (followed && id in listedIds) continue
            scheduler.replaceReminders(id, emptySet())
            val replaced = id in replacedIds
            if (followed && replaced) announceScrub(id)
            if (!followed || replaced) memory.forget(id)
        }
    }

    private fun announceScrub(launchId: String) {
        val previous = memory.lastKnown(launchId)?.takeIf { it.hasPreciseTime() } ?: return
        if (previous.status != SCRUBBED) {
            scheduler.post(StatusChanged(launchId, previous.name, previous.status, SCRUBBED))
        }
    }

    @Synchronized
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
        // Neither will lift off as planned, though only a scrub says the try was called off.
        if (update.status == SCRUBBED || update.overdue) {
            scheduler.replaceReminders(update.launchId, emptySet())
            return
        }
        scheduler.replaceReminders(
            update.launchId,
            reminderPoints().map { Reminder(update.launchId, update.name, it, target - it) }.toSet(),
        )
    }
}

/** The status we give a try we infer was scrubbed. */
internal const val SCRUBBED = "Scrubbed"

/**
 * Precisions finer than a day. A coarser one is Date TBD or Time TBD; so is an unseen value, which
 * must pass through without being taken as precise (ADR-0005).
 */
private val PRECISE = setOf("Second", "Minute", "Hour")

private fun LaunchUpdate.hasPreciseTime() = targetTime != null && targetTimePrecision in PRECISE
