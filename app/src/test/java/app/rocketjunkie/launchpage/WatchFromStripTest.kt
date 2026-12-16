package app.rocketjunkie.launchpage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.watch.LocalStreamPlayer
import app.rocketjunkie.watch.StreamPlayer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: a Launch page opened from a live item of the strip, with that Stream chosen to watch. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class WatchFromStripTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** Records which videos the page asks to play, and draws nothing. */
    private val played = mutableListOf<String>()
    private val fakePlayer = StreamPlayer { videoId, _, _ ->
        androidx.compose.runtime.SideEffect { if (videoId !in played) played += videoId }
    }

    private fun show(watchStreamId: String?) {
        val response = LaunchDetailJson.parse(fixture("launch-detail-two-youtube.json"), NOW)
        val state = LaunchPageState.Loaded(
            detail = response.detail,
            freshness = DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalStreamPlayer provides fakePlayer) {
                LaunchPageScreen(
                    state = state, moment = Moment(NOW, 5_000), settings = LaunchListSettings(),
                    onBack = {}, onRetry = {}, onOpenLaunch = {}, watchStreamId = watchStreamId,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun theChosenStreamIsSelectedAndPlaysWithoutAnotherTap() {
        show(watchStreamId = "3")
        assertEquals(listOf("BBBBBBBBBBB"), played)
        // It leads the page, so the best Stream is now one of the others.
        composeRule.onAllNodes(hasText("Fan stream")).assertCountEquals(1)
    }

    @Test
    fun withoutAChoiceNothingPlaysUntilTheUserTapsWatch() {
        show(watchStreamId = null)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun aStreamTheLaunchNoLongerHasFallsBackToTheBestOneNotPlaying() {
        show(watchStreamId = "99")
        assertEquals(emptyList<String>(), played)
        composeRule.onAllNodes(hasText("Watch")).assertCountEquals(1)
    }
}
