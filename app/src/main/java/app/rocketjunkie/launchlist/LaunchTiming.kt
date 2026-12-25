package app.rocketjunkie.launchlist

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** The three groups of the list, in the order they are shown. */
enum class LaunchGroup { NEXT_UP, DATE_TBD, RECENT }

/** What a row shows for timing. None of these is ever a negative countdown. */
sealed interface RowTiming {
    /** A live countdown to [target]; [remaining] is positive. */
    data class Countdown(val remaining: Duration, val target: Instant) : RowTiming

    /** A dated Launch with no ticking countdown (on hold): just its target time. */
    data class TargetTime(val target: Instant) : RowTiming

    /** Time TBD: the day is known (as the UTC calendar date), the hour is not. */
    data class TimeTbd(val day: Instant) : RowTiming

    /** Date TBD: shown as given ("NET March 2027"), with no countdown. */
    data class DateTbd(val precision: String?, val target: Instant?) : RowTiming

    /** The API says the target time and window passed with no liftoff reported. */
    data object Overdue : RowTiming

    /** The phone's clock passed the target time before a refresh arrived. */
    data object AwaitingUpdate : RowTiming

    /** In flight or finished: the status label says it all. */
    data object StatusOnly : RowTiming

    /** An Event that has begun and not yet ended (#28). */
    data object Underway : RowTiming
}

data class LaunchRow(val launch: ApiLaunch, val group: LaunchGroup, val timing: RowTiming)

/**
 * The grouping and row-state rules of the list screen (issue #11). Pure: a Launch plus "now" in,
 * its group and timing out, so the rules are tested without any UI.
 */
object LaunchTiming {
    /** Which group a Launch is in; null when it is a finished Launch older than [recentFor]. */
    fun group(launch: ApiLaunch, now: Instant, recentFor: Duration): LaunchGroup? = when {
        launch.state.isOutcome -> {
            val t = launch.targetTime
            if (t == null || !t.isBefore(now.minus(recentFor))) LaunchGroup.RECENT else null
        }
        launch.dateTbd -> LaunchGroup.DATE_TBD
        else -> LaunchGroup.NEXT_UP
    }

    fun timing(launch: ApiLaunch, now: Instant): RowTiming {
        val target = launch.targetTime
        return when (launch.state) {
            LaunchState.SCRUBBED, LaunchState.SUCCESS, LaunchState.FAILURE, LaunchState.IN_FLIGHT -> RowTiming.StatusOnly
            LaunchState.GO, LaunchState.TO_BE_CONFIRMED, LaunchState.HOLD, LaunchState.UNKNOWN -> when {
                launch.dateTbd || target == null -> RowTiming.DateTbd(launch.targetTimePrecision, target)
                // Time TBD never counts down. Its target is the start of its day, so it only
                // becomes Overdue once the whole day has passed.
                launch.timeTbd -> if (!now.isBefore(dayEnd(target))) RowTiming.Overdue else RowTiming.TimeTbd(dayStart(target))
                launch.overdue -> RowTiming.Overdue
                launch.state == LaunchState.HOLD -> RowTiming.TargetTime(target)
                !target.isAfter(now) -> RowTiming.AwaitingUpdate
                else -> RowTiming.Countdown(Duration.between(now, target), target)
            }
        }
    }

    /** The rows of the list, in group order and sorted within each group. */
    fun rows(launches: List<ApiLaunch>, now: Instant, recentFor: Duration): List<LaunchRow> {
        val rows = launches.mapNotNull { l ->
            group(l, now, recentFor)?.let { LaunchRow(l, it, timing(l, now)) }
        }
        val byTime = compareBy<LaunchRow, Instant?>(nullsLast()) { it.launch.targetTime }.thenBy { it.launch.name }.thenBy { it.launch.id }
        return rows.sortedWith(compareBy<LaunchRow> { it.group }.then { a, b ->
            if (a.group == LaunchGroup.RECENT) byTime.compare(b, a) else byTime.compare(a, b)
        })
    }

    /**
     * The Launch for the large card at the top of the list, from Next up: one in flight, else the
     * soonest with a countdown, so an Overdue Launch does not take the place of one still to watch.
     */
    fun spotlight(rows: List<LaunchRow>): LaunchRow? {
        val next = rows.filter { it.group == LaunchGroup.NEXT_UP }
        return next.firstOrNull { it.launch.state == LaunchState.IN_FLIGHT }
            ?: next.firstOrNull { it.timing is RowTiming.Countdown }
            ?: next.firstOrNull()
    }

    /**
     * Our reading of the API's `overdue` rule, used until the backend serves the flag: the target
     * time and the launch window have both passed (as of [asOf], the server's time), the Launch is
     * not in flight, finished or Scrubbed, and it has a time to be late for.
     */
    fun isOverdue(
        state: LaunchState,
        dateTbd: Boolean,
        timeTbd: Boolean,
        targetTime: Instant?,
        windowEnd: Instant?,
        asOf: Instant,
    ): Boolean {
        if (state.isOutcome || state == LaunchState.IN_FLIGHT || dateTbd || targetTime == null) return false
        if (timeTbd) return !asOf.isBefore(dayEnd(targetTime))
        return !targetTime.isAfter(asOf) && (windowEnd == null || !windowEnd.isAfter(asOf))
    }

    /** The UTC calendar day of a Day-precision (or coarser) target time. */
    private fun dayStart(t: Instant): Instant = t.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant()

    private fun dayEnd(t: Instant): Instant = dayStart(t).plus(1, ChronoUnit.DAYS)
}
