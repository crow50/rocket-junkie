package app.rocketjunkie.events

import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.RowTiming
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: Events in the app (#28): reading `GET /events`, what the list's chips show, the groups and timing of an Event
 * row, and keeping the Events between refreshes. The JSON is shaped like docs/api.md's real example plus synthetic Events.
 */
@RunWith(RobolectricTestRunner::class)
class EventsTest {
    private val recentFor = Duration.ofHours(24)

    private fun event(
        id: String = "1",
        name: String = "Event $id",
        type: String? = "Docking",
        group: EventGroup = EventGroup.ALWAYS,
        date: Instant? = NOW.plus(Duration.ofHours(3)),
        precision: String? = "Minute",
        dateTbd: Boolean = false,
        timeTbd: Boolean = false,
        duration: Duration? = Duration.ofHours(1),
        live: Boolean = false,
        launches: List<String> = emptyList(),
        streams: List<ApiEventStream> = emptyList(),
    ) = ApiEvent(id, name, type, group, date, precision, dateTbd, timeTbd, duration, "ISS", live, launches, streams)

    private val stream = ApiEventStream("s1", "https://www.youtube.com/watch?v=aaaaaaaaaaa", hidden = false, live = false, publisher = "NASA", playbackKind = "youtube")
    private val hiddenStream = ApiEventStream("s2", "https://x.com/nasa/status/1", hidden = true, live = false, publisher = "NASA", playbackKind = "open_link")

    // Reading the body.

    private val body = """{"dataAsOf":"2026-12-21T12:00:00.000Z","events":[
      {"id":"1","name":"Crew-13 Crew Dragon Relocation","type":{"id":"25","name":"Spacecraft Relocation"},"group":"always",
       "date":"2026-12-21T11:20:00Z","datePrecision":"Minute","dateTbd":false,"timeTbd":false,"durationSeconds":4995,"location":"International Space Station",
       "webcastLive":true,"launchIds":["7","8"],
       "streams":[{"url":"https://www.youtube.com/watch?v=R19FrlmQu7I","hidden":false,"live":true,"publisher":"NASA","playbackKind":"youtube"},
                  {"url":"https://x.com/nasa/status/1","hidden":true,"live":false,"publisher":"NASA","playbackKind":"open_link"}]},
      {"id":"2","name":"A Flyby","type":null,"group":"somethingnew","date":null,"datePrecision":null,"streams":[]},
      {"id":"3","name":"Briefing","type":{"name":"Press Event"},"group":"press","date":"2026-12-22T15:30:00Z","datePrecision":"Minute","dateTbd":false,"timeTbd":false,"durationSeconds":null},
      {"name":"No id"},
      "not an object"
    ]}"""

    @Test
    fun readsTheEventsOfARealResponseAndSkipsOnesItCannotRead() {
        val events = EventsJson.parse(body)

        assertEquals(listOf("1", "2", "3"), events.map { it.id })
        val relocation = events[0]
        assertEquals("Spacecraft Relocation", relocation.typeName)
        assertEquals(EventGroup.ALWAYS, relocation.group)
        assertEquals(Instant.parse("2026-12-21T11:20:00Z"), relocation.date)
        assertEquals(Duration.ofSeconds(4995), relocation.duration)
        assertEquals(Instant.parse("2026-12-21T11:20:00Z").plusSeconds(4995), relocation.end)
        assertTrue(relocation.webcastLive)
        assertEquals(listOf("7", "8"), relocation.launchIds)
        assertEquals(2, relocation.streams.size)
        assertEquals(listOf("https://www.youtube.com/watch?v=R19FrlmQu7I"), relocation.visibleStreams.map { it.url })
    }

    @Test
    fun aGroupItDoesNotKnowIsListedOnlyWithAStreamAndAnEventWithNoDateIsDateTbd() {
        val flyby = EventsJson.parse(body)[1]
        assertEquals(EventGroup.WITH_STREAM, flyby.group)
        assertTrue(flyby.dateTbd)
        assertNull(flyby.date)
        assertNull(EventsJson.parse(body)[2].duration)
    }

    @Test
    fun theLiveNowStripTakesAnEventOnlyWhenItsWebcastIsOnAndAStreamIsLiveVisibleAndPlaysInTheApp() {
        val live = stream.copy(id = "live", live = true)
        val events = listOf(
            event("on", date = NOW.plus(Duration.ofHours(2)), live = true, streams = listOf(live)),
            event("earlier", date = NOW.minus(Duration.ofMinutes(5)), live = true, streams = listOf(live.copy(id = "live2"))),
            event("webcast-off", live = false, streams = listOf(live)), // the flag counts only while the webcast is on
            event("not-live-stream", live = true, streams = listOf(stream)),
            event("hidden-live", live = true, streams = listOf(hiddenStream.copy(live = true))),
            event("external", live = true, streams = listOf(live.copy(playbackKind = "open_link"))),
        )

        assertEquals(listOf("earlier" to "live2", "on" to "live"), LiveEvents.of(events).map { it.event.id to it.streamId })
    }

    @Test
    fun aBodyThatIsNotAnEventListIsUnreadable() {
        assertFalse(EventsJson.isReadable("""{"launches":[]}"""))
        assertFalse(EventsJson.isReadable("<html>"))
        assertTrue(EventsJson.isReadable("""{"events":[]}"""))
    }

    // The chips.

    private val launchesOnly = EventFilter(launches = true)
    private val eventsOnly = EventFilter(events = true)
    private val everything = listOf(
        event("dock", group = EventGroup.ALWAYS),
        event("flyby-no-stream", type = "Flyby", group = EventGroup.WITH_STREAM),
        event("flyby-stream", type = "Flyby", group = EventGroup.WITH_STREAM, streams = listOf(stream)),
        event("flyby-hidden", type = "Flyby", group = EventGroup.WITH_STREAM, streams = listOf(hiddenStream)),
        event("press", type = "Press Event", group = EventGroup.PRESS, streams = listOf(stream)),
    )

    private fun shown(filter: EventFilter) = EventListing.rows(everything, filter, NOW, recentFor).map { it.event.id }.sorted()

    @Test
    fun theDefaultViewLeavesOutPressEventsAndShowsOnlyWithStreamEventsThatHaveAVisibleStream() {
        assertEquals(listOf("dock", "flyby-stream"), shown(EventFilter()))
        assertEquals(EventKind.entries.toSet() - EventKind.PRESS, EventKind.DEFAULT)
    }

    @Test
    fun pressEventsComeInWhenTheirKindIsTickedAndCanBeTheOnlyKind() {
        assertEquals(listOf("dock", "flyby-stream", "press"), shown(EventFilter(kinds = EventKind.entries.toSet())))
        assertEquals(listOf("press"), shown(eventsOnly.copy(kinds = setOf(EventKind.PRESS))))
    }

    // #200: the kinds are ticked in a sheet, and what is not ticked is not shown, in any view.
    @Test
    fun anEventOfAKindThatIsNotTickedIsNotShown() {
        val noDocking = EventKind.entries.toSet() - EventKind.DOCKING
        assertEquals(listOf("flyby-stream", "press"), shown(EventFilter(kinds = noDocking)))
        assertEquals(listOf("flyby-stream", "press"), shown(eventsOnly.copy(kinds = noDocking)))
        assertEquals(listOf("press"), shown(EventFilter(kinds = setOf(EventKind.PRESS))))
        assertEquals(emptyList<String>(), shown(EventFilter(kinds = setOf(EventKind.SPACEWALK))))
    }

    @Test
    fun theKindsComeFromTheTypeNameAndAPressGroupAndAnythingNewIsOther() {
        fun kind(type: String?, group: EventGroup = EventGroup.ALWAYS) = EventKind.of(event("x", type = type, group = group))
        assertEquals(EventKind.SPACEWALK, kind("EVA"))
        assertEquals(EventKind.SPACEWALK, kind("Spacewalk"))
        assertEquals(EventKind.DOCKING, kind("Docking"))
        assertEquals(EventKind.DOCKING, kind("Undocking"))
        assertEquals(EventKind.DOCKING, kind("Spacecraft Relocation"))
        assertEquals(EventKind.LANDING, kind("Landing"))
        assertEquals(EventKind.PRESS, kind("Press Conference"))
        assertEquals(EventKind.PRESS, kind("Anything", group = EventGroup.PRESS))
        assertEquals(EventKind.TEST, kind("Static Fire"))
        assertEquals(EventKind.TEST, kind("Wet Dress Rehearsal"))
        assertEquals(EventKind.OTHER, kind("Flyby"))
        assertEquals(EventKind.OTHER, kind(null))
    }

    @Test
    fun theChoiceIsKeptAndNeverEmpty() {
        val persistence = InMemoryEventKindPersistence()
        val store = EventKindStore(persistence)
        assertEquals(EventKind.DEFAULT, store.kinds.value)

        store.set(setOf(EventKind.SPACEWALK, EventKind.DOCKING))
        store.set(emptySet())
        assertEquals(setOf(EventKind.SPACEWALK, EventKind.DOCKING), store.kinds.value)
        assertEquals(setOf(EventKind.SPACEWALK, EventKind.DOCKING), EventKindStore(persistence).kinds.value)
    }

    @Test
    fun theLaunchesChipHidesEventsAndTheEventsChipHidesLaunches() {
        assertEquals(emptyList<String>(), shown(launchesOnly))
        assertTrue(EventFilter().showLaunches && EventFilter().showEvents)
        assertTrue(launchesOnly.showLaunches && !launchesOnly.showEvents)
        assertTrue(!eventsOnly.showLaunches && eventsOnly.showEvents)
        // Both on is both, as neither is.
        assertTrue(EventFilter(launches = true, events = true).let { it.showLaunches && it.showEvents })
    }

    @Test
    fun followedKeepsOnlyTheFollowedEventsAndShowsAFollowedPressEventWithoutTheChip() {
        val followed = setOf(eventFollowKey("press"), eventFollowKey("flyby-no-stream"), "a-launch-id")
        fun followedShown(filter: EventFilter) =
            EventListing.rows(everything, filter.copy(followedOnly = true), NOW, recentFor, followed).map { it.event.id }.sorted()

        // What is followed shows whether or not its group would, and nothing else does.
        assertEquals(listOf("flyby-no-stream", "press"), followedShown(EventFilter()))
        assertEquals(listOf("flyby-no-stream", "press"), followedShown(eventsOnly))
        // The Launches chip still narrows to launches; and with nothing followed there are no Events.
        assertEquals(emptyList<String>(), followedShown(launchesOnly))
        assertEquals(emptyList<String>(), EventListing.rows(everything, EventFilter(followedOnly = true), NOW, recentFor).map { it.event.id })
        assertTrue(EventFilter(followedOnly = true).let { it.showLaunches && it.showEvents })
    }

    @Test
    fun anEventIsFollowedUnderItsPageKeyApartFromEveryLaunchId() {
        assertEquals("event:7", eventFollowKey("7"))
        assertEquals(setOf("7"), followedEventIds(setOf("event:7", "0b9e56a2-6c10-4f43-b1a5-1f0c5a8f3a11")))
    }

    // Groups and timing.

    @Test
    fun anEventAheadIsNextUpWithACountdownAndOneThatHasBegunIsUnderway() {
        val ahead = event(date = NOW.plus(Duration.ofHours(3)))
        assertEquals(LaunchGroup.NEXT_UP, EventListing.group(ahead, NOW, recentFor))
        assertEquals(RowTiming.Countdown(Duration.ofHours(3), ahead.date!!), EventListing.timing(ahead, NOW))

        val begun = event(date = NOW.minus(Duration.ofMinutes(20)), duration = Duration.ofHours(1))
        assertEquals(LaunchGroup.NEXT_UP, EventListing.group(begun, NOW, recentFor))
        assertEquals(RowTiming.Underway, EventListing.timing(begun, NOW))
    }

    @Test
    fun anEventThatHasEndedIsRecentForADayAndThenGone() {
        val ended = event(date = NOW.minus(Duration.ofHours(5)), duration = Duration.ofHours(1))
        assertEquals(LaunchGroup.RECENT, EventListing.group(ended, NOW, recentFor))
        assertEquals(RowTiming.StatusOnly, EventListing.timing(ended, NOW))

        val old = event(date = NOW.minus(Duration.ofDays(3)), duration = Duration.ofHours(1))
        assertNull(EventListing.group(old, NOW, recentFor))
    }

    @Test
    fun aDateTbdEventIsInTheDateTbdGroupWithNoCountdownAndATimeTbdEventNeverCountsDown() {
        val month = event(date = Instant.parse("2027-01-31T00:00:00Z"), precision = "Month", dateTbd = true)
        assertEquals(LaunchGroup.DATE_TBD, EventListing.group(month, NOW, recentFor))
        assertTrue(EventListing.timing(month, NOW) is RowTiming.DateTbd)

        val day = event(date = Instant.parse("2026-12-24T00:00:00Z"), precision = "Day", timeTbd = true, duration = null)
        assertEquals(LaunchGroup.NEXT_UP, EventListing.group(day, NOW, recentFor))
        assertTrue(EventListing.timing(day, NOW) is RowTiming.TimeTbd)
    }

    @Test
    fun rowsAreInGroupOrderAndByTimeWithinAGroupLatestFirstInRecent() {
        val rows = EventListing.rows(
            listOf(
                event("later", date = NOW.plus(Duration.ofHours(9))),
                event("sooner", date = NOW.plus(Duration.ofHours(2))),
                event("ended-early", date = NOW.minus(Duration.ofHours(9))),
                event("ended-late", date = NOW.minus(Duration.ofHours(4))),
                event("tbd", date = Instant.parse("2027-01-31T00:00:00Z"), dateTbd = true),
            ),
            EventFilter(), NOW, recentFor,
        )
        assertEquals(listOf("sooner", "later", "tbd", "ended-late", "ended-early"), rows.map { it.event.id })
    }

    // Keeping the Events.

    private class FakeEvents(vararg answers: FetchResult) : EventSource {
        val answers = ArrayDeque(answers.toList())
        val etags = mutableListOf<String?>()
        override fun fetch(etag: String?): FetchResult {
            etags += etag
            return if (answers.size > 1) answers.removeFirst() else answers.first()
        }
    }

    @Test
    fun refreshingKeepsTheEventsAndSendsTheEtagBackAndUnchangedChangesNothing() = runBlocking {
        val source = FakeEvents(FetchResult.Fresh(body, "\"e1\"", NOW), FetchResult.NotModified(NOW))
        val store = EventsStore(source)

        store.refresh()
        val first = store.events.value
        store.refresh()

        assertEquals(3, first.size)
        assertEquals(listOf(null, "\"e1\""), source.etags)
        assertTrue(store.events.value === first)
    }

    @Test
    fun aFailureAnUnreadableBodyOrAnOlderWorkerKeepsWhatIsHeld() = runBlocking {
        val source = FakeEvents(
            FetchResult.Fresh(body, "\"e1\"", NOW),
            FetchResult.Unavailable(offline = true),
            FetchResult.Fresh("<html>", "\"e2\"", NOW),
            FetchResult.NotFound,
        )
        val store = EventsStore(source)
        store.refresh()
        val held = store.events.value

        repeat(3) { store.refresh() }

        assertTrue(store.events.value === held)
    }

    @Test
    fun theLastGoodCopyIsShownAtOnceNextTimeAndABadCopyIsIgnored() = runBlocking {
        val cache = InMemoryEventsCache()
        EventsStore(FakeEvents(FetchResult.Fresh(body, "\"e1\"", NOW)), cache).refresh()

        val restored = EventsStore(FakeEvents(FetchResult.NotModified(NOW)), cache)
        restored.restore()
        assertEquals(3, restored.events.value.size)

        cache.save("<html>", "\"x\"")
        val bad = EventsStore(FakeEvents(FetchResult.NotModified(NOW)), cache)
        bad.restore()
        assertEquals(emptyList<ApiEvent>(), bad.events.value)
    }
}
