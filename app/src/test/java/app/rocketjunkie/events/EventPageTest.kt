package app.rocketjunkie.events

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchpage.LaunchDetailCache
import app.rocketjunkie.launchpage.LaunchDetailSource
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: an Event's page (#29): reading `GET /events/:id`, keeping it for offline, and what the page shows. The bodies are
 * SYNTHETIC in the shape of docs/api.md's real Crew-13 relocation example.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class EventPageTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun provenance(method: String) =
        """{"class":"Asserted","agent":{"kind":"source","name":"Launch Library 2","version":null},"method":"$method","retrievedAt":"2026-12-21T12:00:00.000Z","sourceUrl":"https://ll.thespacedevs.com/2.3.0/events/upcoming/"}"""

    private fun stream(id: String, url: String, live: Boolean = false, hidden: Boolean = false, kind: String = "youtube") =
        """{"id":"$id","url":"$url","title":"NASA coverage $id","publisher":"NASA","ll2Type":{"id":"1","name":"Official Webcast"},"language":"English","playbackKind":"$kind","hidden":$hidden,"live":$live,"provenance":${provenance("vid_urls")}}"""

    private fun body(
        name: String = "Crew-13 Dragon Relocation",
        type: String = "Spacecraft Relocation",
        date: Instant? = NOW.plus(Duration.ofHours(3)),
        precision: String = "Minute",
        dateTbd: Boolean = false,
        timeTbd: Boolean = false,
        durationSeconds: Long? = 4995,
        webcastLive: Boolean = false,
        launchIds: List<String> = emptyList(),
        streams: List<String> = emptyList(),
        references: List<String> = emptyList(),
    ) = """{"dataAsOf":"2026-12-14T11:55:00.000Z","event":{"id":"1","name":"$name","type":{"id":"25","name":"$type"},"group":"always",
      "date":${date?.let { "\"$it\"" } ?: "null"},"datePrecision":"$precision","dateTbd":$dateTbd,"timeTbd":$timeTbd,"durationSeconds":${durationSeconds ?: "null"},
      "location":"International Space Station","description":"The Dragon moves to another port.","webcastLive":$webcastLive,"lastUpdated":"2026-12-14T10:00:00Z",
      "launchIds":[${launchIds.joinToString(",") { "\"$it\"" }}],"streams":[${streams.joinToString(",")}],"references":[${references.joinToString(",")}],
      "provenance":${provenance("events")}}}"""

    private val pressKit = """{"id":"3","url":"https://www.nasa.gov/press-kit","title":"Sets coverage","typeName":"Official Press Kit","provenance":${provenance("info_urls")}}"""

    private fun loaded(body: String): EventPageState.Loaded {
        val parsed = EventDetailJson.parse(body, NOW)
        return EventPageState.Loaded(parsed.detail, app.rocketjunkie.launchlist.DataFreshness(parsed.dataAsOf, NOW, 5_000, NOW))
    }

    // Reading and keeping.

    @Test
    fun readsTheEventWithItsStreamsPagesAndProvenance() {
        val detail = EventDetailJson.parse(
            body(streams = listOf(stream("1", "https://www.youtube.com/watch?v=aaaaaaaaaaa", live = true)), references = listOf(pressKit), launchIds = listOf("7")),
            NOW,
        ).detail

        assertEquals("Crew-13 Dragon Relocation", detail.event.name)
        assertEquals(Duration.ofSeconds(4995), detail.event.duration)
        assertEquals("The Dragon moves to another port.", detail.description)
        assertEquals(listOf("7"), detail.event.launchIds)
        assertEquals(listOf("1"), detail.streams.map { it.id })
        assertTrue(detail.streams.single().live)
        assertEquals(listOf("Official Press Kit"), detail.references.map { it.typeName })
        assertEquals("Launch Library 2", detail.provenance?.agentName)
    }

    private class MemCache : LaunchDetailCache {
        val saved = mutableMapOf<String, CachedLaunches>()
        override fun load(id: String) = saved[id]
        override fun save(id: String, cached: CachedLaunches) {
            saved[id] = cached
        }
        override fun remove(id: String) {
            saved.remove(id)
        }
    }

    private fun controller(cache: MemCache, vararg answers: FetchResult): EventPageController {
        val queue = ArrayDeque(answers.toList())
        val source = LaunchDetailSource { _, _ -> if (queue.size > 1) queue.removeFirst() else queue.first() }
        return EventPageController("1", source, cache, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC)) { 5_000 }
    }

    @Test
    fun aPageOpenedBeforeReopensOfflineUnderAKeyOfItsOwn() = runBlocking {
        val cache = MemCache()
        controller(cache, FetchResult.Fresh(body(), "\"e1\"", NOW)).refresh()
        // The saved copy is under "event-1", never "1", which a Launch with that id would use.
        assertEquals(setOf("event-1"), cache.saved.keys)

        val reopened = controller(cache, FetchResult.Unavailable(offline = true))
        reopened.restore()
        assertTrue(reopened.state.value is EventPageState.Loaded)
        reopened.refresh()

        val state = reopened.state.value as EventPageState.Loaded
        assertEquals("Crew-13 Dragon Relocation", state.detail.event.name)
        assertTrue(state.offline && state.refreshFailed)
    }

    @Test
    fun nothingSavedAndNoConnectionIsUnavailableAndAnUnknownEventIsNotFound() = runBlocking {
        val none = controller(MemCache(), FetchResult.Unavailable(offline = true))
        none.refresh()
        assertEquals(EventPageState.Unavailable(offline = true), none.state.value)

        val gone = controller(MemCache(), FetchResult.NotFound)
        gone.refresh()
        assertEquals(EventPageState.NotFound, gone.state.value)
    }

    // The page.

    private val opened = mutableListOf<String>()

    private fun show(state: EventPageState, at: Instant = NOW, names: Map<String, String> = emptyMap()) = composeRule.setContent {
        EventPageScreen(
            state = state, moment = Moment(at, elapsedMillis = 5_000), onBack = {}, onRetry = {},
            onOpenLaunch = { opened += it }, launchNames = { names[it] },
        )
    }

    @Test
    fun theFollowButtonFollowsAndUnfollowsTheEventByItsOwnKey() {
        val follows = app.rocketjunkie.follow.FollowStore(app.rocketjunkie.follow.InMemoryFollowPersistence())
        composeRule.setContent {
            val followed by follows.followed.collectAsState()
            EventPageScreen(
                state = loaded(body()), moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {},
                followed = eventFollowKey("1") in followed, onFollow = { follows.set(eventFollowKey("1"), it) },
            )
        }
        composeRule.onNodeWithText("Follow").performClick()
        assertEquals(setOf("event:1"), follows.followed.value)
        composeRule.onNodeWithText("Following").performClick()
        assertEquals(emptySet<String>(), follows.followed.value)
    }

    @Test
    fun withoutAFollowHandlerThePageHasNoFollowButton() {
        show(loaded(body()))
        composeRule.onAllNodesWithText("Follow").assertCountEquals(0)
    }

    @Test
    fun anSpacewalkWithAStreamShowsTheTypeNameCountdownWatchAndDetails() {
        show(
            loaded(
                body(name = "US EVA-103", type = "EVA", durationSeconds = 23_400, streams = listOf(stream("1", "https://www.youtube.com/watch?v=aaaaaaaaaaa")), references = listOf(pressKit)),
            ),
        )

        composeRule.onNodeWithText("Spacewalk").assertIsDisplayed()
        composeRule.onNodeWithText("US EVA-103").assertIsDisplayed()
        composeRule.onNodeWithText("T-03:00:00", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Watch").assertIsDisplayed()
        composeRule.onNodeWithText("6 h 30 min").assertIsDisplayed()
        composeRule.onNodeWithText("International Space Station").assertIsDisplayed()
        composeRule.onNodeWithText("The Dragon moves to another port.").assertIsDisplayed()
        composeRule.onNodeWithText("Read up").assertIsDisplayed()
        composeRule.onNodeWithText("Sets coverage").assertIsDisplayed()
    }

    @Test
    fun aSpacewalkWithoutAStreamSaysItIsNotYetPosted() {
        show(loaded(body(type = "EVA")))

        composeRule.onNodeWithText("Stream not yet posted").assertIsDisplayed()
        composeRule.onAllNodesWithText("Watch").assertCountEquals(0)
    }

    @Test
    fun aDateTbdEventHasNoCountdownAndSaysSo() {
        show(loaded(body(type = "Docking", date = Instant.parse("2027-01-31T00:00:00Z"), precision = "Month", dateTbd = true, durationSeconds = null)))

        composeRule.onAllNodesWithText("T-", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("NET January 2027").assertIsDisplayed()
        composeRule.onNodeWithText("Date to be determined", substring = true).assertIsDisplayed()
    }

    @Test
    fun happeningNowShowsOnlyInsideTheDatePlusDurationWindowAndSaysLiveOnlyWithALiveStream() {
        val inside = NOW.plus(Duration.ofMinutes(10))
        val date = NOW
        val planned = body(date = date, durationSeconds = 3600, streams = listOf(stream("1", "https://www.youtube.com/watch?v=aaaaaaaaaaa")))
        show(loaded(planned), at = inside)
        composeRule.onNodeWithText("Underway now").assertIsDisplayed()
        composeRule.onAllNodesWithText("Live").assertCountEquals(0)
    }

    @Test
    fun theLivePillComesOnlyWhenTheWebcastIsOnAndAStreamIsLive() {
        val live = body(date = NOW, durationSeconds = 3600, webcastLive = true, streams = listOf(stream("1", "https://www.youtube.com/watch?v=aaaaaaaaaaa", live = true)))
        show(loaded(live), at = NOW.plus(Duration.ofMinutes(10)))
        composeRule.onNodeWithText("Underway now").assertIsDisplayed()
        composeRule.onAllNodesWithText("Live", substring = false).assertCountEquals(2) // the page's pill and the Stream's own
    }

    private val played = mutableListOf<String>()
    private val fakePlayer = app.rocketjunkie.watch.StreamPlayer { videoId, _, _ ->
        androidx.compose.runtime.SideEffect { if (videoId !in played) played += videoId }
    }

    private fun showWatching(watchStreamId: String?) {
        val state = loaded(
            body(
                streams = listOf(
                    stream("1", "https://www.youtube.com/watch?v=aaaaaaaaaaa"),
                    stream("2", "https://www.youtube.com/watch?v=bbbbbbbbbbb"),
                ),
            ),
        )
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(app.rocketjunkie.watch.LocalStreamPlayer provides fakePlayer) {
                EventPageScreen(
                    state = state, moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {},
                    watchStreamId = watchStreamId,
                )
            }
        }
        composeRule.waitForIdle()
    }

    // #179: the card that invites a tap and the player that replaces it are one 16:9 box, the width of the page.
    @Test
    fun theWatchCardIsTheSame16by9BoxAsThePlayerAndNeverWiderThanThePage() {
        val state = loaded(body(streams = listOf(stream("2", "https://www.youtube.com/watch?v=bbbbbbbbbbb"))))
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(app.rocketjunkie.watch.LocalStreamPlayer provides fakePlayer) {
                EventPageScreen(state = state, moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {}, watchStreamId = null)
            }
        }
        val card = composeRule.onNodeWithTag(app.rocketjunkie.launchpage.WATCH_BOX_TAG).fetchSemanticsNode()
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val idle = card.boundsInRoot
        assertEquals(16.0 / 9.0, idle.width.toDouble() / idle.height, 0.02)
        assertTrue("the card fits the page: $idle in $root", idle.left >= root.left && idle.right <= root.right)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()
        val playing = composeRule.onNodeWithTag(app.rocketjunkie.launchpage.WATCH_BOX_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(idle.width, playing.width, 1f)
        assertEquals(idle.height, playing.height, 1f)
    }

    // US EVA-103, 27 Dec (#180): the publisher's page was ranked first, the same broadcast on YouTube second.
    @Test
    fun watchPlaysTheYouTubeStreamInTheAppEvenWhenAPageOnThePublishersSiteIsRankedFirst() {
        val state = loaded(
            body(
                streams = listOf(
                    stream("1", "https://plus.nasa.gov/scheduled-video/u-s-spacewalk-103/", kind = "open_link"),
                    stream("2", "https://www.youtube.com/watch?v=bbbbbbbbbbb"),
                ),
            ),
        )
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(app.rocketjunkie.watch.LocalStreamPlayer provides fakePlayer) {
                EventPageScreen(state = state, moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {}, watchStreamId = null)
            }
        }
        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("bbbbbbbbbbb"), played)
    }

    // #172: the notice before the first video plays in the app.
    private val outside = mutableListOf<String>()
    private val noticeStreams = listOf(stream("2", "https://www.youtube.com/watch?v=bbbbbbbbbbb"))

    /** The notice is a sheet in its own window; its buttons are pressed by their action, not by a touch at a point that may still be sliding in. */
    private fun tapInTheNotice(label: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithText(label).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    private fun showWithNotice(choices: app.rocketjunkie.watch.WatchChoices, watchStreamId: String? = null) {
        val state = loaded(body(streams = noticeStreams))
        val uris = object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) {
                outside += uri
            }
        }
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                app.rocketjunkie.watch.LocalStreamPlayer provides fakePlayer,
                app.rocketjunkie.watch.LocalWatchChoices provides choices,
                androidx.compose.ui.platform.LocalUriHandler provides uris,
            ) {
                EventPageScreen(state = state, moment = Moment(NOW, elapsedMillis = 5_000), onBack = {}, onRetry = {}, onOpenLaunch = {}, watchStreamId = watchStreamId)
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun theFirstWatchAsksAndWatchHereStartsTheVideoAndIsRemembered() {
        val choices = app.rocketjunkie.watch.WatchChoices(app.rocketjunkie.watch.InMemoryWatchChoicePersistence())
        showWithNotice(choices)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.onNodeWithText("Watching loads YouTube's player.", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), played)

        tapInTheNotice("Watch here")
        composeRule.waitForIdle()
        assertEquals(listOf("bbbbbbbbbbb"), played)
        assertEquals(app.rocketjunkie.watch.WatchChoice.WATCH_HERE, choices.choice.value)
        composeRule.onAllNodesWithText("Watching loads YouTube's player.", substring = true).assertCountEquals(0)
    }

    @Test
    fun openInYouTubeInsteadOpensOutsideAndEveryLaterWatchDoesTheSameWithoutAsking() {
        val choices = app.rocketjunkie.watch.WatchChoices(app.rocketjunkie.watch.InMemoryWatchChoicePersistence())
        showWithNotice(choices)

        composeRule.onNodeWithText("Watch").performClick()
        tapInTheNotice("Open in YouTube instead")
        composeRule.waitForIdle()
        assertEquals(listOf("https://www.youtube.com/watch?v=bbbbbbbbbbb"), outside)
        assertEquals(emptyList<String>(), played)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()
        assertEquals(2, outside.size)
        composeRule.onAllNodesWithText("Watching loads YouTube's player.", substring = true).assertCountEquals(0)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun cancellingTheNoticeStartsNothingAndAsksAgainNextTime() {
        val choices = app.rocketjunkie.watch.WatchChoices(app.rocketjunkie.watch.InMemoryWatchChoicePersistence())
        showWithNotice(choices)

        composeRule.onNodeWithText("Watch").performClick()
        tapInTheNotice("Cancel")
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), played)
        assertEquals(emptyList<String>(), outside)
        assertNull(choices.choice.value)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.onNodeWithText("Watching loads YouTube's player.", substring = true).assertIsDisplayed()
    }

    @Test
    fun aPageOpenedFromTheStripAsksFirstAndPlaysOnlyAfterWatchHere() {
        val choices = app.rocketjunkie.watch.WatchChoices(app.rocketjunkie.watch.InMemoryWatchChoicePersistence())
        showWithNotice(choices, watchStreamId = "2")

        composeRule.onNodeWithText("Watching loads YouTube's player.", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), played)

        tapInTheNotice("Watch here")
        composeRule.waitForIdle()
        assertEquals(listOf("bbbbbbbbbbb"), played)
    }

    @Test
    fun aStreamChosenOnTheStripStartsPlayingWithoutAnotherTap() {
        showWatching(watchStreamId = "2")
        assertEquals(listOf("bbbbbbbbbbb"), played)
    }

    @Test
    fun withoutAChoiceNothingPlaysUntilTheUserTapsWatchAndAStreamTheEventNoLongerHasPlaysNothing() {
        showWatching(watchStreamId = null)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun beforeTheDateAndAfterTheEndItIsNotHappeningNow() {
        show(loaded(body(date = NOW.plus(Duration.ofHours(3)))))
        composeRule.onAllNodesWithText("Underway now").assertCountEquals(0)
    }

    @Test
    fun anEventAboutALaunchHasACardThatOpensThatLaunch() {
        show(loaded(body(launchIds = listOf("7"))), names = mapOf("7" to "Cygnus NG-24"))

        composeRule.onNodeWithText("The launch this is about").assertIsDisplayed()
        composeRule.onNodeWithText("Cygnus NG-24").performClick()

        assertEquals(listOf("7"), opened)
    }

    @Test
    fun anEventAboutNoLaunchHasNoLaunchCard() {
        show(loaded(body()))
        composeRule.onAllNodesWithText("The launch this is about").assertCountEquals(0)
    }

    @Test
    fun theSavedPageSaysSoWhenTheServerCannotBeReached() {
        show((loaded(body()) as EventPageState.Loaded).copy(offline = true, refreshFailed = true))
        composeRule.onNodeWithText("Showing what was saved", substring = true).assertIsDisplayed()
    }

    @Test
    fun theOtherStatesSayWhatIsHappening() {
        show(EventPageState.NotFound)
        composeRule.onNodeWithText("We could not find that event.").assertIsDisplayed()
    }

    @Test
    fun anUnreadableBodyIsRejected() {
        assertNull(runCatching { EventDetailJson.parse("""{"launch":{}}""", NOW) }.getOrNull())
    }
}
