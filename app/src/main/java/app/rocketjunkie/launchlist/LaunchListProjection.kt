package app.rocketjunkie.launchlist

import app.rocketjunkie.ads.AdPlacement
import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.EventFilter
import app.rocketjunkie.events.EventKind
import app.rocketjunkie.events.EventListing
import app.rocketjunkie.events.ListEntries
import app.rocketjunkie.events.ListEntry
import app.rocketjunkie.events.LiveEvent
import app.rocketjunkie.events.LiveEvents
import app.rocketjunkie.launchpage.TimelineStep
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.LaunchVisibility
import app.rocketjunkie.visibility.VisibilityEstimate
import app.rocketjunkie.visibility.VisibilitySnapshot
import app.rocketjunkie.visibility.estimate

/**
 * Filter-chip state for the Launch list (#28, #200, #222).
 * Neither [launchesOnly] nor [eventsOnly] on shows both.
 */
data class ListFilterState(
    val followedOnly: Boolean = false,
    val launchesOnly: Boolean = false,
    val eventsOnly: Boolean = false,
    val eventKinds: Set<EventKind> = EventKind.DEFAULT,
) {
    fun toEventFilter(): EventFilter = EventFilter(
        launches = launchesOnly,
        events = eventsOnly,
        kinds = eventKinds,
        followedOnly = followedOnly,
    )

    fun toggleFollowed(): ListFilterState = copy(followedOnly = !followedOnly)

    fun toggleLaunches(): ListFilterState {
        val next = !launchesOnly
        return copy(launchesOnly = next, eventsOnly = if (next) false else eventsOnly)
    }

    fun setEventsScope(eventsOnly: Boolean): ListFilterState = copy(eventsOnly = eventsOnly, launchesOnly = false)
}

/** Summary of the unified Events filter chip (#200). */
data class EventsChipSummary(
    val present: List<EventKind>,
    val onCount: Int,
    val kindsChanged: Boolean,
    val eventsActive: Boolean,
)

/** One grouped section of the list (Next up, Date TBD, or Recent). */
data class LaunchListSection(
    val group: LaunchGroup,
    val spotlight: ListEntry?,
    val entries: List<ListEntry>,
    /** Index within [entries] after which the native ad sits, or null when no ad appears in this section. */
    val adAfter: Int?,
)

/** Pure UI model projected for [LoadedList] (#222), testable without Compose or Robolectric. */
data class LaunchListModel(
    val strip: List<StripItem>,
    val liveEvents: List<LiveEvent>,
    val showStrip: Boolean,
    val needsHomePrompt: Boolean,
    val isEmpty: Boolean,
    val sections: List<LaunchListSection>,
    val estimates: Map<String, VisibilityEstimate>,
    val trackedLaunchId: String?,
    val needsTimeline: Boolean,
    val tracker: TrackerView?,
    val missionClock: MissionClockView?,
)

/**
 * Pure projection of list filtering, strip suppression, spotlight exclusion, visibility estimates,
 * tracker/mission-clock selection, section merging, ad placement, and problem/stale usage events (#222).
 */
object LaunchListProjection {
    /** Which problem event the screen currently shows, if any (#87). */
    fun problemEvent(state: LaunchListState): UsageEvent? = when (state) {
        is LaunchListState.Failed -> if (state.offline) UsageEvent.ListOffline else UsageEvent.ListFailed
        is LaunchListState.Loaded -> if (state.offline) UsageEvent.ListOffline else if (state.refreshFailed) UsageEvent.ListFailed else null
        LaunchListState.Loading -> null
    }

    /** Whether the loaded data has aged past [settings.staleAfter]. */
    fun isStale(state: LaunchListState, moment: Moment, settings: LaunchListSettings): Boolean =
        state is LaunchListState.Loaded &&
            (state.freshness.age(moment.elapsedMillis, moment.wall)?.let { it > settings.staleAfter } ?: false)

    /** Present Event kinds and active/changed badge state for the Events chip (#200). */
    fun eventsChip(events: List<ApiEvent>, filter: ListFilterState): EventsChipSummary {
        val present = events.map { EventKind.of(it) }.distinct().sorted()
        val onCount = present.count { it in filter.eventKinds }
        val kindsChanged = filter.eventKinds != EventKind.DEFAULT
        return EventsChipSummary(
            present = present,
            onCount = onCount,
            kindsChanged = kindsChanged,
            eventsActive = filter.eventsOnly || kindsChanged,
        )
    }

    fun project(
        state: LaunchListState.Loaded,
        events: List<ApiEvent>,
        followed: Set<String>,
        filter: EventFilter,
        visibility: VisibilitySnapshot,
        moment: Moment,
        settings: LaunchListSettings,
        timelines: Map<String, List<TimelineStep>>,
        hasAd: Boolean,
    ): LaunchListModel {
        val shownLaunches = if (filter.followedOnly) state.launches.filter { it.id in followed } else state.launches
        val rows = if (filter.showLaunches) LaunchTiming.rows(shownLaunches, moment.wall, settings.recentFor) else emptyList()
        val eventRows = EventListing.rows(events, filter, moment.wall, settings.recentFor, followed)

        // Events with a Stream live now sit in the strip too, unless the chips narrow the list to launches.
        val liveEvents = if (filter.showEvents) LiveEvents.of(events) else emptyList()
        val strip = LiveStrip.items(state.launches, moment.wall, settings.stripNextUp)
        val showStrip = !filter.followedOnly && (strip.isNotEmpty() || liveEvents.isNotEmpty())

        // What the Live now strip already shows is not also the spotlight (#201); the strip is hidden for Followed.
        val inStrip = if (filter.followedOnly) {
            emptySet()
        } else {
            strip.filterIsInstance<StripItem.Live>().mapTo(HashSet()) { it.launch.id } +
                liveEvents.map { "event-" + it.event.id }
        }
        val spotlight = ListEntries.spotlight(
            rows.filterNot { it.launch.id in inStrip },
            eventRows.filterNot { "event-" + it.event.id in inStrip },
            moment.wall,
        )

        // The tracker (#55) and mission clock (#198): for the spotlight Launch only.
        val trackedLaunch = (spotlight as? ListEntry.OfLaunch)?.row?.launch
        val inTrackerWindow = trackedLaunch?.let { FlightTracker.inWindow(it, moment.wall) } == true
        val missionClock = trackedLaunch?.let { MissionClock.view(it, timelines[it.id], moment.wall) }
        val needsTimeline = inTrackerWindow || (trackedLaunch?.let { MissionClock.applies(it, moment.wall) } == true)
        val tracker = if (missionClock != null) null else trackedLaunch?.let { FlightTracker.view(it, timelines[it.id], moment.wall) }

        val visibilities = rows.associate { it.launch.id to visibility.of(it.launch) }
        val estimates = visibilities.mapNotNull { (id, v) -> v.estimate?.let { id to it } }.toMap()
        val needsHomePrompt = LaunchVisibility.NeedsHome in visibilities.values

        val sections = LaunchGroup.entries.mapNotNull { group ->
            val members = rows.filter { it.group == group }
            val happenings = eventRows.filter { it.group == group }
            if (members.isEmpty() && happenings.isEmpty()) return@mapNotNull null

            val sectionSpotlight = spotlight?.takeIf { it.group == group }
            // Launches and Events together, ordered by time (latest first in Recent), excluding the spotlight.
            val entries = ListEntries.merge(
                members.filter { spotlight?.key != it.launch.id },
                happenings.filter { spotlight?.key != "event-" + it.event.id },
                reverse = group == LaunchGroup.RECENT,
            )
            // The one ad (#21): after the third row of Next up (the spotlight is the first), and nowhere else.
            val spotlightRows = if (sectionSpotlight != null) 1 else 0
            val adAfter = if (hasAd && group == LaunchGroup.NEXT_UP && AdPlacement.fits(spotlightRows + entries.size)) {
                AdPlacement.AFTER_ROW - spotlightRows
            } else {
                null
            }
            LaunchListSection(group = group, spotlight = sectionSpotlight, entries = entries, adAfter = adAfter)
        }

        val isEmpty = rows.isEmpty() && eventRows.isEmpty() && (state.freshness.dataAsOf != null || filter.followedOnly)
        return LaunchListModel(
            strip = strip,
            liveEvents = liveEvents,
            showStrip = showStrip,
            needsHomePrompt = needsHomePrompt,
            isEmpty = isEmpty,
            sections = sections,
            estimates = estimates,
            trackedLaunchId = trackedLaunch?.id,
            needsTimeline = needsTimeline,
            tracker = tracker,
            missionClock = missionClock,
        )
    }
}
