package app.rocketjunkie.launchlist

import app.rocketjunkie.launchpage.TimelineStep
import java.time.Duration
import java.time.Instant

/** Where a planned step stands against the clock. */
enum class WheelState { PASSED, CURRENT, NEXT, LATER }

/** One row of the wheel: a planned step, where it stands, and for the next one how long until it. */
data class WheelRow(val step: TimelineStep, val state: WheelState, val wait: Duration? = null)

/**
 * What the mission clock shows (#198): the T+ time, and the wheel of planned steps around it. [plan] is false when there is no timeline
 * to roll, so only the clock is drawn, with a note that its times are estimates.
 */
data class MissionClockView(val elapsed: Duration, val rows: List<WheelRow>, val plan: Boolean)

/**
 * For a Launch that is In Flight with no live stream to watch (#198): a T+ clock from its target time (the actual T-0 Launch Library 2
 * gives after liftoff) and its planned steps (#107) rolling past like the events wheel of a launch broadcast. It is the plan on the
 * clock, Derived, never a report: each step is marked planned.
 */
object MissionClock {
    /** The steps on the wheel: the one before the current, the current, and this many to come. */
    const val AHEAD = 4

    fun applies(launch: ApiLaunch, now: Instant): Boolean {
        val target = launch.targetTime ?: return false
        if (launch.state != LaunchState.IN_FLIGHT || launch.liveStreamId != null) return false
        if (launch.dateTbd || launch.timeTbd) return false
        // A time not known to the minute gives no T-0 to count from.
        if (launch.targetTimePrecision != "Minute" && launch.targetTimePrecision != "Second") return false
        // A clock that reads before T-0 is the phone's clock being a little behind, not a launch not yet flown: it starts at T+0.
        return !now.isBefore(target.minusSeconds(TOLERANCE_SECONDS))
    }

    fun view(launch: ApiLaunch, steps: List<TimelineStep>?, now: Instant): MissionClockView? {
        if (!applies(launch, now)) return null
        val elapsed = maxOf(Duration.ZERO, Duration.between(launch.targetTime!!, now))
        // Only the steps from liftoff on: the ones before it were for the countdown.
        val ascent = steps.orEmpty().filter { it.offsetSeconds >= 0 }.sortedBy { it.offsetSeconds }
        if (ascent.isEmpty()) return MissionClockView(elapsed, emptyList(), plan = false)
        val seconds = elapsed.seconds
        val passed = ascent.filter { it.offsetSeconds <= seconds }
        val ahead = ascent.filter { it.offsetSeconds > seconds }.take(AHEAD)
        val rows = buildList {
            passed.dropLast(1).lastOrNull()?.let { add(WheelRow(it, WheelState.PASSED)) }
            passed.lastOrNull()?.let { add(WheelRow(it, WheelState.CURRENT)) }
            ahead.forEachIndexed { i, step ->
                add(if (i == 0) WheelRow(step, WheelState.NEXT, Duration.ofSeconds(step.offsetSeconds - seconds)) else WheelRow(step, WheelState.LATER))
            }
        }
        return MissionClockView(elapsed, rows, plan = true)
    }

    private const val TOLERANCE_SECONDS = 120L
}
