package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.TimelineStep
import java.time.Duration
import java.time.Instant

/** What the spotlight card's tracker shows (#55): the planned step the Launch should be at, the next one, and the wait for it. */
data class TrackerView(
    /** The last planned step whose time has come, or null before the first one in the window. */
    val current: TimelineStep?,
    /** The next planned step, or null after the last one in the window. */
    val next: TimelineStep?,
    /** Until [next], on the clock; null when there is none. */
    val untilNext: Duration?,
    /** The clock says it has lifted off but nothing has confirmed it: shown in amber, so the plan is never read as a report. */
    val liftoffNotConfirmed: Boolean,
)

/**
 * The tracker (#55, decided 22 Dec): from the Launch's planned timeline (#107) it works out which planned step a Launch should be at
 * while it is in its window, from the clock. It is the plan, never live tracking (Launch Library 2 has no live position), so it is
 * Derived, says so, and stops on a hold or a scrub. It runs from 40 minutes before liftoff to 15 minutes after, and uses only the
 * steps in that range: Ariane 62's timeline has none before liftoff, and Starship's runs past 22 hours.
 */
object FlightTracker {
    val BEFORE: Duration = Duration.ofMinutes(40)
    val AFTER: Duration = Duration.ofMinutes(15)

    /** Whether the Launch is one a tracker could be shown for now: a time known to the minute, a try still going, inside the window. */
    fun inWindow(launch: ApiLaunch, now: Instant): Boolean {
        val target = launch.targetTime ?: return false
        if (launch.dateTbd || launch.timeTbd || launch.overdue) return false
        if (launch.targetTimePrecision != "Minute" && launch.targetTimePrecision != "Second") return false
        // A hold, a scrub, a failure, or a try not yet confirmed stops it: the plan no longer says where the rocket should be.
        if (launch.state != LaunchState.GO && launch.state != LaunchState.IN_FLIGHT && launch.state != LaunchState.SUCCESS) return false
        val elapsed = Duration.between(target, now)
        return elapsed >= BEFORE.negated() && elapsed <= AFTER
    }

    /** The tracker for [launch] at [now] from its planned [steps], or null: outside the window, no step in it, or a Launch not to follow. */
    fun view(launch: ApiLaunch, steps: List<TimelineStep>?, now: Instant): TrackerView? {
        if (steps.isNullOrEmpty() || !inWindow(launch, now)) return null
        val target = launch.targetTime!!
        val from = -BEFORE.seconds
        val to = AFTER.seconds
        val used = steps.filter { it.offsetSeconds in from..to }.sortedBy { it.offsetSeconds }
        if (used.isEmpty()) return null
        val elapsed = Duration.between(target, now).seconds
        val current = used.lastOrNull { it.offsetSeconds <= elapsed }
        val next = used.firstOrNull { it.offsetSeconds > elapsed }
        return TrackerView(
            current = current,
            next = next,
            untilNext = next?.let { Duration.ofSeconds(it.offsetSeconds - elapsed) },
            // From T-0 the clock runs on its own, until the state says it is in flight (or over).
            liftoffNotConfirmed = elapsed >= 0 && launch.state == LaunchState.GO,
        )
    }
}
