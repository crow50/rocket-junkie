package app.rocketjunkie.launchlist

import app.rocketjunkie.events.ApiEvent
import app.rocketjunkie.events.ApiEventStream
import app.rocketjunkie.events.EventGroup
import app.rocketjunkie.events.EventKind
import app.rocketjunkie.events.ListEntry
import app.rocketjunkie.events.eventFollowKey
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.VisibilitySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Pure-JVM tests for [LaunchListProjection] and [ListFilterState] (#222). */
class LaunchListProjectionTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val moment = Moment(now, elapsedMillis = 5_000)
    private val settings = LaunchListSettings()
    private val freshness = DataFreshness(dataAsOf = now, serverTime = now, fetchedElapsedMillis = 5_000, fetchedWall = now)
    private val pad = GeoPoint(28.56, -80.58)
    private val home = GeoPoint(28.4, -80.6)

    private fun launch(
        id: String,
        targetTime: Instant? = now.plusSeconds(3600),
        liveStreamId: String? = null,
        state: LaunchState = LaunchState.GO,
        dateTbd: Boolean = false,
    ) = ApiLaunch(
        id = id,
        name = "Launch $id",
        status = "Go",
        targetTime = targetTime,
        targetTimePrecision = if (dateTbd) "Month" else "Minute",
        dateTbd = dateTbd,
        timeTbd = false,
        windowEnd = null,
        rocket = "Falcon 9",
        padName = "LC-39A",
        state = state,
        overdue = false,
        liveStreamId = liveStreamId,
        padPosition = pad,
    )

    private fun event(
        id: String,
        typeName: String = "EVA",
        group: EventGroup = EventGroup.ALWAYS,
        date: Instant = now.plusSeconds(1800),
        live: Boolean = false,
    ) = ApiEvent(
        id = id,
        name = "Event $id",
        typeName = typeName,
        group = group,
        date = date,
        datePrecision = "Minute",
        dateTbd = false,
        timeTbd = false,
        duration = Duration.ofHours(1),
        location = "ISS",
        webcastLive = live,
        launchIds = emptyList(),
        streams = if (live) listOf(ApiEventStream("s1", "https://example.org", hidden = false, live = true, publisher = "NASA", playbackKind = null)) else emptyList(),
    )

    @Test
    fun filterTransitionsKeepLaunchesAndEventsMutuallyExclusive() {
        val initial = ListFilterState()
        val launchesOnly = initial.toggleLaunches()
        assertTrue(launchesOnly.launchesOnly)
        assertFalse(launchesOnly.eventsOnly)

        val eventsOnly = launchesOnly.setEventsScope(eventsOnly = true)
        assertTrue(eventsOnly.eventsOnly)
        assertFalse(eventsOnly.launchesOnly)

        val backToLaunches = eventsOnly.toggleLaunches()
        assertTrue(backToLaunches.launchesOnly)
        assertFalse(backToLaunches.eventsOnly)
    }

    @Test
    fun liveStripItemsAreExcludedFromSpotlightExceptUnderFollowed() {
        val live = launch("live-1", targetTime = now.plusSeconds(600), liveStreamId = "stream-1")
        val next = launch("next-2", targetTime = now.plusSeconds(7200))
        val loaded = LaunchListState.Loaded(listOf(live, next), freshness)

        // Default view: strip shows live-1, so spotlight moves to next-2.
        val defaultModel = LaunchListProjection.project(
            state = loaded,
            events = emptyList(),
            followed = setOf("live-1", "next-2"),
            filter = ListFilterState().toEventFilter(),
            visibility = VisibilitySnapshot(home),
            moment = moment,
            settings = settings,
            timelines = emptyMap(),
            hasAd = false,
        )
        assertTrue(defaultModel.showStrip)
        val defaultSpotlight = defaultModel.sections.first().spotlight as ListEntry.OfLaunch
        assertEquals("next-2", defaultSpotlight.row.launch.id)

        // Followed view: strip is hidden, so live-1 returns as the spotlight.
        val followedModel = LaunchListProjection.project(
            state = loaded,
            events = emptyList(),
            followed = setOf("live-1", "next-2"),
            filter = ListFilterState(followedOnly = true).toEventFilter(),
            visibility = VisibilitySnapshot(home),
            moment = moment,
            settings = settings,
            timelines = emptyMap(),
            hasAd = false,
        )
        assertFalse(followedModel.showStrip)
        val followedSpotlight = followedModel.sections.first().spotlight as ListEntry.OfLaunch
        assertEquals("live-1", followedSpotlight.row.launch.id)
    }

    @Test
    fun needsHomePromptAppearsOnlyWhenHomeIsUnsetAndEligibleLaunchExists() {
        val eligible = launch("1")
        val loaded = LaunchListState.Loaded(listOf(eligible), freshness)

        val noHome = LaunchListProjection.project(
            state = loaded, events = emptyList(), followed = emptySet(),
            filter = ListFilterState().toEventFilter(), visibility = VisibilitySnapshot(null),
            moment = moment, settings = settings, timelines = emptyMap(), hasAd = false,
        )
        assertTrue(noHome.needsHomePrompt)
        assertTrue(noHome.estimates.isEmpty())

        val withHome = LaunchListProjection.project(
            state = loaded, events = emptyList(), followed = emptySet(),
            filter = ListFilterState().toEventFilter(), visibility = VisibilitySnapshot(home),
            moment = moment, settings = settings, timelines = emptyMap(), hasAd = false,
        )
        assertFalse(withHome.needsHomePrompt)
        assertTrue("1" in withHome.estimates)
    }

    @Test
    fun adPlacementAppearsOnlyInNextUpWhenEnoughRowsExist() {
        val launches = (1..5).map { i -> launch("$i", targetTime = now.plusSeconds(3600L * i)) }
        val loaded = LaunchListState.Loaded(launches, freshness)

        val withAd = LaunchListProjection.project(
            state = loaded, events = emptyList(), followed = emptySet(),
            filter = ListFilterState().toEventFilter(), visibility = VisibilitySnapshot(home),
            moment = moment, settings = settings, timelines = emptyMap(), hasAd = true,
        )
        val nextUp = withAd.sections.single { it.group == LaunchGroup.NEXT_UP }
        // Spotlight is row 1; ad sits after row 3 total, so after 2 entries in `entries`.
        assertEquals(2, nextUp.adAfter)

        val withoutAd = LaunchListProjection.project(
            state = loaded, events = emptyList(), followed = emptySet(),
            filter = ListFilterState().toEventFilter(), visibility = VisibilitySnapshot(home),
            moment = moment, settings = settings, timelines = emptyMap(), hasAd = false,
        )
        assertNull(withoutAd.sections.single().adAfter)
    }

    @Test
    fun followedFilterShowsFollowedEventsEvenWhenPress() {
        val press = event("p1", typeName = "Press Event", group = EventGroup.PRESS)
        val loaded = LaunchListState.Loaded(emptyList(), freshness)

        val model = LaunchListProjection.project(
            state = loaded,
            events = listOf(press),
            followed = setOf(eventFollowKey("p1")),
            filter = ListFilterState(followedOnly = true).toEventFilter(),
            visibility = VisibilitySnapshot(home),
            moment = moment,
            settings = settings,
            timelines = emptyMap(),
            hasAd = false,
        )
        assertFalse(model.isEmpty)
        val spot = model.sections.single().spotlight as ListEntry.OfEvent
        assertEquals("p1", spot.row.event.id)
    }

    @Test
    fun problemEventAndStalenessDetection() {
        assertEquals(UsageEvent.ListOffline, LaunchListProjection.problemEvent(LaunchListState.Failed(offline = true)))
        assertEquals(UsageEvent.ListFailed, LaunchListProjection.problemEvent(LaunchListState.Failed(offline = false)))
        assertNull(LaunchListProjection.problemEvent(LaunchListState.Loading))

        val loaded = LaunchListState.Loaded(emptyList(), freshness)
        assertFalse(LaunchListProjection.isStale(loaded, moment, settings))
        val later = Moment(now.plus(settings.staleAfter).plusSeconds(1), elapsedMillis = 5_000 + settings.staleAfter.toMillis() + 1_000)
        assertTrue(LaunchListProjection.isStale(loaded, later, settings))
    }

    @Test
    fun eventsChipSummaryTracksActiveAndChangedKinds() {
        val events = listOf(
            event("1", typeName = "EVA"),
            event("2", typeName = "Press Event", group = EventGroup.PRESS),
        )
        val defaultSummary = LaunchListProjection.eventsChip(events, ListFilterState())
        assertFalse(defaultSummary.kindsChanged)
        assertFalse(defaultSummary.eventsActive)
        assertEquals(2, defaultSummary.present.size)

        val customKinds = ListFilterState(eventKinds = setOf(EventKind.SPACEWALK))
        val customSummary = LaunchListProjection.eventsChip(events, customKinds)
        assertTrue(customSummary.kindsChanged)
        assertTrue(customSummary.eventsActive)
        assertEquals(1, customSummary.onCount)
    }
}
