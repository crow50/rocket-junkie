package app.rocketjunkie.launchpage

import java.time.Instant

/** One planned step, as the read API gives it (issue #107, docs/api.md): seconds from liftoff, negative before it. */
data class TimelineStep(val offsetSeconds: Long, val name: String, val description: String?)

/**
 * A Launch's planned timeline: what Launch Library 2 lists, in its order, with the retrieval it came from. Null on a [LaunchDetail] until a
 * detailed lookup has shown one; [steps] is empty when LL2 lists none. It is a plan, never a report of what happened.
 */
data class ApiTimeline(val steps: List<TimelineStep>, val provenance: Provenance)

/** What the Timeline section shows, worked out from the steps and the Launch's current Target time. */
object TimelineView {
    /** The ascent and the landing: from T minus 1 hour through T plus 15 minutes, shown first. */
    const val FIRST_FROM_SECONDS = -3_600L
    const val FIRST_TO_SECONDS = 900L

    /** The steps shown before "Show all": those within the first view, in the API's order. */
    fun firstView(steps: List<TimelineStep>): List<TimelineStep> = steps.filter { it.offsetSeconds in FIRST_FROM_SECONDS..FIRST_TO_SECONDS }

    /**
     * The steps to draw. All of them when [expanded] or when none falls in the first view (there is then nothing to fold), else the first view.
     */
    fun shown(steps: List<TimelineStep>, expanded: Boolean): List<TimelineStep> {
        val first = firstView(steps)
        return if (expanded || first.isEmpty()) steps else first
    }

    /** Whether there are steps beyond the first view to offer with "Show all N steps". */
    fun hasMore(steps: List<TimelineStep>): Boolean = firstView(steps).let { it.isNotEmpty() && it.size < steps.size }

    /** "T-7m", "T+8m24s", "T+1h6m7s", "T+0": an offset from liftoff in its largest units, with no zero parts between. */
    fun offsetLabel(seconds: Long): String {
        val sign = if (seconds < 0) "-" else "+"
        val a = kotlin.math.abs(seconds)
        val h = a / 3_600
        val m = a % 3_600 / 60
        val s = a % 60
        if (a == 0L) return "T+0"
        return buildString {
            append("T").append(sign)
            if (h > 0) append(h).append("h")
            if (m > 0 || (h > 0 && s > 0)) append(m).append("m")
            if (s > 0) append(s).append("s")
        }
    }

    /**
     * The moment of a step: the Launch's *current* Target time plus its offset, so it moves when the Target time does. Null when the time is
     * not known to the hour (Date TBD, Time TBD or coarser), where only offsets are shown.
     */
    fun moment(targetTime: Instant?, dateTbd: Boolean, timeTbd: Boolean, step: TimelineStep): Instant? =
        if (targetTime == null || dateTbd || timeTbd) null else targetTime.plusSeconds(step.offsetSeconds)
}
