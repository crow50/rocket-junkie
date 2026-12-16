package app.rocketjunkie.launchlist

import java.time.Duration
import java.time.Instant

/** One item of the strip at the top of the list (issue #14). */
sealed interface StripItem {
    val launch: ApiLaunch

    /** A Launch with a Stream that is live now; one tap watches [streamId]. */
    data class Live(override val launch: ApiLaunch, val streamId: String) : StripItem

    /** One of the next dated Launches, timed by the same rules as a row of the list. */
    data class Next(val row: LaunchRow) : StripItem {
        override val launch: ApiLaunch get() = row.launch
    }
}

/**
 * Which Launches the strip shows. Pure: Launches plus "now" in, items out, so the rules are tested
 * without any UI. Timing and grouping come from [LaunchTiming], the same code the list's rows use.
 */
object LiveStrip {
    /**
     * How many of the next Launches the strip shows when the setting is not changed: none. The list
     * already has a Next up group right below, so the strip is only for what is live now.
     */
    const val DEFAULT_NEXT_COUNT = 0

    /**
     * The Launches with a live Stream, by target time, then the next [nextCount] dated Launches
     * that are not already among them. A Time TBD or Date TBD Launch never appears.
     */
    fun items(launches: List<ApiLaunch>, now: Instant, nextCount: Int = DEFAULT_NEXT_COUNT): List<StripItem> {
        val live = launches
            .filter { it.liveStreamId != null }
            .sortedWith(compareBy<ApiLaunch, Instant?>(nullsLast()) { it.targetTime }.thenBy { it.name }.thenBy { it.id })
            .map { StripItem.Live(it, it.liveStreamId!!) }
        val liveIds = live.mapTo(HashSet()) { it.launch.id }
        val next = LaunchTiming.rows(launches, now, Duration.ZERO)
            .filter { it.group == LaunchGroup.NEXT_UP && it.launch.id !in liveIds && !it.launch.timeTbd && it.launch.targetTime != null }
            .take(nextCount.coerceAtLeast(0))
            .map { StripItem.Next(it) }
        return live + next
    }
}
