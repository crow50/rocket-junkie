package app.rocketjunkie.launchpage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.watch.LocalStreamPlayer
import app.rocketjunkie.watch.StreamPlayer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: starting a stream is counted where it happens (#82), whichever way it is started. Only the kind of event
 * is counted, never which Launch or Stream, and `screen_watch` is not one of them: it says the screen was shown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class StreamStartEventsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val events = mutableListOf<UsageEvent>()
    private val opened = mutableListOf<String>()

    /** What the player reports when it is shown: nothing, or these YouTube error codes in turn. */
    private var errors: List<Int> = emptyList()
    private val fakePlayer = StreamPlayer { _, onError, _ ->
        androidx.compose.runtime.LaunchedEffect(errors) { errors.forEach(onError) }
    }

    private fun show(watchStreamId: String? = null, openLinkStream: Boolean = false) {
        val response = LaunchDetailJson.parse(fixture("launch-detail-two-youtube.json"), NOW)
        // No Stream is one the app can play itself: the best opens in the browser or the YouTube app. (With another that
        // plays in the app, that one is the default instead: #180.)
        val detail = if (openLinkStream) {
            response.detail.copy(streams = response.detail.streams.map { it.copy(playbackKind = "open_link", url = if (it.id == "1") "https://example.test/webcast" else it.url) })
        } else {
            response.detail
        }
        val state = LaunchPageState.Loaded(
            detail = detail,
            freshness = DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW),
        )
        val uris = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalStreamPlayer provides fakePlayer, LocalUriHandler provides uris, LocalUsage provides { events += it }) {
                LaunchPageScreen(
                    state = state, moment = Moment(NOW, 5_000), settings = LaunchListSettings(),
                    onBack = {}, onRetry = {}, onOpenLaunch = {}, watchStreamId = watchStreamId,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aTapOnTheWatchPanelIsOneStreamStartedInTheApp() {
        show()
        assertEquals(emptyList<UsageEvent>(), events)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(UsageEvent.StreamStartedInApp), events)
    }

    @Test
    fun choosingAnotherStreamFromTheListIsAStartToo() {
        show()
        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Fan stream").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(UsageEvent.StreamStartedInApp, UsageEvent.StreamStartedInApp), events)
    }

    @Test
    fun aPageOpenedAlreadyPlayingAStreamCountsOneStartAndNoTapIsNeeded() {
        // From a live item of the strip or a "Stream is live" alert.
        show(watchStreamId = "3")

        assertEquals(listOf(UsageEvent.StreamStartedInApp), events)
    }

    @Test
    fun aPageOpenedWithoutAChosenStreamStartsNothing() {
        show(watchStreamId = null)

        assertEquals(emptyList<UsageEvent>(), events)
    }

    @Test
    fun aStreamTheAppCannotPlayItselfOpensOutsideTheAppAndIsCountedAsExternal() {
        show(openLinkStream = true)

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("https://example.test/webcast"), opened)
        assertEquals(listOf(UsageEvent.StreamStartedExternal), events)
    }

    @Test
    fun aFailureIsCountedOnceEvenIfThePlayerReportsItTwice() {
        errors = listOf(150, 150)
        show()

        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(UsageEvent.StreamStartedInApp, UsageEvent.StreamFailed), events)
    }

    @Test
    fun theOpenInYouTubeFallbackIsCountedWhenTapped() {
        errors = listOf(150)
        show()
        composeRule.onNodeWithText("Watch").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasText("Open in YouTube", substring = true)).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(UsageEvent.StreamStartedInApp, UsageEvent.StreamFailed, UsageEvent.StreamOpenInYouTube), events)
        assertEquals(1, opened.size)
    }
}
