package app.rocketjunkie.alerts

import app.rocketjunkie.events.EventAlerts
import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import java.time.Clock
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
    /** For an Event (#116), what it is called in an alert ("Spacewalk starts in 10 minutes"); null for a Launch. */
    val noun: String? = null,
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
         * Reads an FCM data message about a Launch, in the format the backend publishes (docs/push.md;
         * backend/test/fixtures/push/launch-update.json, which a test here reads too). Every value is a
         * string, and "" means not known. Returns null for a message that is not a readable Launch
         * update, which is then ignored.
         */
        fun fromDataMessage(data: Map<String, String>): LaunchUpdate? {
            // Absent in older messages; a type we do not know is something else, so it is left alone.
            if (data["type"]?.let { it != "launch-update" } == true) return null
            val targetTime = data["targetTime"]?.takeIf { it.isNotEmpty() }?.let {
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
                targetTimePrecision = data["targetTimePrecision"]?.takeIf { it.isNotEmpty() },
                overdue = data["overdue"] == "true",
                previousLaunchId = data["previousLaunchId"],
            )
        }
    }
}

/**
 * What the phone does with a push data message: the Firebase service hands each one to [onMessage]. A
 * message that says a webcast went live or ended (docs/push.md) also goes to [streamAlerts], which reads
 * the Launch's Streams, since the message does not name one.
 */
class PushMessages(
    private val alerts: LaunchAlerts,
    private val streamAlerts: StreamAlerts? = null,
    /** The same for followed Events (#116): an `event-update` message goes to these, never to the Launch alerts. */
    private val eventAlerts: LaunchAlerts? = null,
    private val eventStreamAlerts: StreamAlerts? = null,
    /** Told that a readable message arrived (counted if the user opted in), never which Launch. */
    private val onReceived: () -> Unit = {},
) {
    fun onMessage(data: Map<String, String>) {
        if (data["type"] == EventAlerts.TYPE) {
            val update = EventAlerts.fromDataMessage(data) ?: return
            onReceived()
            eventAlerts?.onPush(update)
            if (EventAlerts.changes(data).any { it == "stream-live" || it == "stream-ended" }) eventStreamAlerts?.onStreamChange(update.launchId, update.name)
            return
        }
        val update = LaunchUpdate.fromDataMessage(data) ?: return
        onReceived()
        alerts.onPush(update)
        val kinds = data["change"].orEmpty().split(',')
        if ("stream-live" in kinds || "stream-ended" in kinds) streamAlerts?.onStreamChange(update.launchId, update.name)
    }
}

/** LL2's statuses once a Launch has lifted off or is over. The status alert carries the news from then on (#103). */
private val AFTER_LIFTOFF = setOf("Launch in Flight", "Launch Successful", "Launch Failure", "Launch was a Partial Failure", "Payload Deployed")

private const val TO_BE_CONFIRMED = "To Be Confirmed"

/** A move of the Target time smaller than this is not announced (#103): it does not change what a person reads. */
private val SMALLEST_ANNOUNCED_MOVE: Duration = Duration.ofMinutes(1)

/** How a change of the Target time is announced (#103). The reminders are set again to the second whichever it is. */
internal enum class TimeMove { NONE, MOVED, CONFIRMED }

/**
 * [NONE] once the Launch has lifted off or is over (the status alert carries that, and LL2 tweaks the actual T-0 for hours);
 * [NONE] for a move under a minute; [CONFIRMED] when a placeholder of a To Be Confirmed Launch is replaced by a time; else [MOVED].
 */
internal fun timeMove(previous: LaunchUpdate, now: LaunchUpdate): TimeMove {
    if (previous.status in AFTER_LIFTOFF || now.status in AFTER_LIFTOFF) return TimeMove.NONE
    val from = previous.targetTime ?: return TimeMove.NONE
    val to = now.targetTime ?: return TimeMove.NONE
    if (Duration.between(from, to).abs() < SMALLEST_ANNOUNCED_MOVE) return TimeMove.NONE
    return if (previous.status == TO_BE_CONFIRMED && now.noun == null) TimeMove.CONFIRMED else TimeMove.MOVED
}

/** A T-minus reminder: [lead] before the Target time, shown at [at]. */
data class Reminder(val launchId: String, val launchName: String, val lead: Duration, val at: Instant, val noun: String? = null)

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
    /** For an Event, its kind of thing, for the wording; null for a Launch. */
    val noun: String? = null,
    /** The first real time replacing a To Be Confirmed placeholder (#103): said as confirmed, not as moved. */
    val confirmed: Boolean = false,
) : ChangeAlert

data class StatusChanged(
    override val launchId: String,
    override val launchName: String,
    val from: String,
    val to: String,
    /** A scrub whose next try is already followed in its place (#102), which the alert says. */
    val followingNextTry: Boolean = false,
) : ChangeAlert

/**
 * A followed Launch's Stream went live (#19). [streamId] is our own Stream id, the read API's `id`, so a
 * tap can open Watch with that Stream selected. [label] names the Stream for the text. A Stream that
 * is [matchedByUs] is third-party and was attached by our own rule (Derived), and the alert says so.
 */
data class StreamWentLive(
    override val launchId: String,
    override val launchName: String,
    val streamId: String,
    val label: String?,
    val matchedByUs: Boolean,
) : ChangeAlert

/** The Stream that [StreamWentLive] told of is no longer live, as Launch Library 2 now says. */
data class StreamEnded(
    override val launchId: String,
    override val launchName: String,
    val streamId: String,
    val label: String?,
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

    /**
     * [to] is the next try of [from], a Launch that was scrubbed (#102). If [from] is followed and nothing was ever decided
     * about [to], follow [to] the same way and return true; otherwise change nothing and return false.
     */
    fun carryOver(from: String, to: String): Boolean = false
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
    private val clock: Clock = Clock.systemUTC(),
    private val reminderPoints: () -> List<Duration>,
) {
    /** When a push last told of each Launch, in this run. A list read before that is older than what is known. */
    private val pushedAt = HashMap<String, Instant>()

    /**
     * Brings alerts up to date with [listed], a list the app has read, and with what is followed now. A
     * remembered Launch that is no longer followed loses its reminders. One replaced by its next try was
     * scrubbed, which is announced; its Follow carries over to the next try (#102), so the next try is followed
     * before anything else here looks at it, and the scrub alert says so.
     *
     * [asOf] is when the list was read: a Launch a push told of after that is newer than the list and is
     * left as the push made it. When the list is not [authoritative] (only the saved copy, which may be
     * older than a push) it fills in only Launches never heard of, and cancels nothing for being missing.
     */
    @Synchronized
    fun sync(listed: List<LaunchUpdate>, asOf: Instant = Instant.MAX, authoritative: Boolean = true) {
        // A chain of tries (a try scrubbed, its next try scrubbed too) may be listed together, so go on until nothing more carries.
        val carriedFrom = HashSet<String>()
        do {
            var carried = false
            for (update in listed) {
                val previous = update.previousLaunchId ?: continue
                if (follows.carryOver(previous, update.launchId)) {
                    carriedFrom += previous
                    carried = true
                }
            }
        } while (carried)
        for (update in listed) {
            if (pushedAt[update.launchId]?.isAfter(asOf) == true) continue
            if (!authoritative && memory.lastKnown(update.launchId) != null) continue
            onUpdate(update)
        }
        val listedIds = listed.mapTo(HashSet()) { it.launchId }
        val replacedIds = listed.mapNotNullTo(HashSet()) { it.previousLaunchId }
        for (id in memory.rememberedIds()) {
            val followed = follows.isFollowed(id)
            if (followed && (id in listedIds || !authoritative)) continue
            scheduler.replaceReminders(id, emptySet())
            val replaced = id in replacedIds
            if (followed && replaced) announceScrub(id, followingNextTry = id in carriedFrom)
            if (!followed || replaced) memory.forget(id)
        }
    }

    /** What a push data message says about a Launch: as [onUpdate], and newer than any list read before now. */
    @Synchronized
    fun onPush(update: LaunchUpdate) {
        pushedAt[update.launchId] = clock.instant()
        onUpdate(update)
    }

    private fun announceScrub(launchId: String, followingNextTry: Boolean = false) {
        val previous = memory.lastKnown(launchId)?.takeIf { it.hasPreciseTime() } ?: return
        if (previous.status != SCRUBBED) {
            scheduler.post(StatusChanged(launchId, previous.name, previous.status, SCRUBBED, followingNextTry))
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
            when (timeMove(previous, update)) {
                TimeMove.NONE -> Unit
                TimeMove.MOVED -> scheduler.post(TargetTimeChanged(update.launchId, update.name, previous.targetTime!!, target, update.noun))
                TimeMove.CONFIRMED ->
                    scheduler.post(TargetTimeChanged(update.launchId, update.name, previous.targetTime!!, target, update.noun, confirmed = true))
            }
        }
        scheduleReminders(update)
    }

    /**
     * Sets the reminders of every followed Launch again from what was last heard of it, from the list or
     * from push, announcing nothing. For when alarms may have been lost or should change kind (the user
     * allowing exact alarms), and the saved list may be older than a push.
     */
    @Synchronized
    fun rescheduleFromMemory() {
        for (id in memory.rememberedIds()) {
            if (follows.isFollowed(id)) memory.lastKnown(id)?.let(::scheduleReminders)
        }
    }

    private fun scheduleReminders(update: LaunchUpdate) {
        // Nothing to remind of without a precise time, or for a try that will not lift off as planned
        // (only a scrub says it was called off).
        if (!update.hasPreciseTime() || update.status == SCRUBBED || update.overdue) {
            scheduler.replaceReminders(update.launchId, emptySet())
            return
        }
        val target = update.targetTime!!
        scheduler.replaceReminders(
            update.launchId,
            reminderPoints().map { Reminder(update.launchId, update.name, it, target - it, update.noun) }.toSet(),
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
