package app.rocketjunkie.launchlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** Seam: the "Live now / Next up" strip as the user sees it on the list screen, driven by fixtures. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h5000dp")
class LiveStripScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val moment = Moment(NOW, elapsedMillis = 5_000)

    private fun loaded(fixture: String = "launches-live-strip.json"): LaunchListState.Loaded {
        val parsed = parsedFixture(fixture)
        return LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW))
    }

    private val opened = mutableListOf<String>()
    private val watched = mutableListOf<Pair<String, String>>()

    private fun show(state: LaunchListState, settings: LaunchListSettings = LaunchListSettings(stripNextUp = 3)) = composeRule.setContent {
        LaunchListScreen(
            state, refreshing = false, moment = moment, settings = settings, onRefresh = {},
            onOpen = { opened += it }, onWatch = { launch, stream -> watched += launch to stream },
        )
    }

    private fun stripItem(id: String) = composeRule.onNodeWithTag(LaunchListTags.STRIP_PREFIX + id)
    private fun inStrip(text: String) = hasText(text) and hasAnyAncestor(hasTestTag(LaunchListTags.STRIP))
    private fun stripItemTexts(id: String): List<String> =
        stripItem(id).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test
    fun liveLaunchesLeadTheStripAndNextUpFollows() {
        show(loaded())
        composeRule.onNodeWithTag(LaunchListTags.STRIP).assertExists()
        composeRule.onAllNodes(inStrip("Live now")).assertCountEquals(2)
        composeRule.onAllNodes(inStrip("Live, in flight")).assertCountEquals(1)
        composeRule.onAllNodes(inStrip("Live, Go")).assertCountEquals(1)
        // Next up after them: 3, 2 and 4, and no more than three.
        for (id in listOf("3", "2", "4")) stripItem(id).assertExists()
        for (id in listOf("5", "6", "7", "8", "9")) composeRule.onNodeWithTag(LaunchListTags.STRIP_PREFIX + id).assertDoesNotExist()
        assertEquals(true, stripItemTexts("1").contains("Live now"))
        assertEquals(false, stripItemTexts("3").contains("Live now"))
    }

    @Test
    fun aNextUpItemShowsItsCountdownLikeARow() {
        show(loaded())
        assertEquals(true, stripItemTexts("2").contains("T-01:00:00"))
    }

    @Test
    fun tappingALiveItemWatchesItsLiveStream() {
        show(loaded())
        stripItem("1").performClick()
        assertEquals(listOf("1" to "1"), watched)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun tappingANextUpItemOpensItsLaunchPage() {
        show(loaded())
        stripItem("2").performScrollTo().performClick()
        assertEquals(listOf("2"), opened)
        assertTrue(watched.isEmpty())
    }

    @Test
    fun whenNothingIsLiveOnlyNextUpShows() {
        val state = loaded()
        show(state.copy(launches = state.launches.map { it.copy(liveStreamId = null) }))
        composeRule.onAllNodes(inStrip("Live now")).assertCountEquals(0)
        stripItem("3").assertExists()
    }

    @Test
    fun byDefaultTheStripHoldsOnlyLiveItems() {
        show(loaded(), LaunchListSettings())
        stripItem("1").assertExists()
        stripItem("10").assertExists()
        stripItem("3").assertDoesNotExist()
    }

    @Test
    fun byDefaultTheStripIsAbsentWhenNothingIsLive() {
        val state = loaded()
        show(state.copy(launches = state.launches.map { it.copy(liveStreamId = null) }), LaunchListSettings())
        composeRule.onNodeWithTag(LaunchListTags.STRIP).assertDoesNotExist()
    }

    @Test
    fun withNothingToShowThereIsNoStrip() {
        show(loaded("launches-empty.json"))
        composeRule.onNodeWithTag(LaunchListTags.STRIP).assertDoesNotExist()
    }

    @Test
    fun aDateTbdOrTimeTbdLaunchIsNeverInTheStrip() {
        show(loaded())
        stripItem("8").assertDoesNotExist()
        stripItem("9").assertDoesNotExist()
    }

    @Test
    fun theNumberOfNextUpItemsFollowsTheSetting() {
        show(loaded(), LaunchListSettings(stripNextUp = 1))
        stripItem("3").assertExists()
        stripItem("2").assertDoesNotExist()
    }

    private fun Instant.plusSeconds(n: Long): Instant = plus(Duration.ofSeconds(n))

    @Test
    fun aRefreshThatFlipsAStreamToLiveMovesItsLaunchIntoLiveNow() {
        val before = loaded()
        val flipped = before.copy(launches = before.launches.map { if (it.id == "2") it.copy(liveStreamId = "2") else it })
        var state by mutableStateOf<LaunchListState>(before)
        composeRule.setContent {
            LaunchListScreen(state, false, moment, LaunchListSettings(stripNextUp = 3), {}, {}, onWatch = { l, s -> watched += l to s })
        }
        composeRule.onAllNodes(inStrip("Live now")).assertCountEquals(2)
        state = flipped
        composeRule.waitForIdle()
        composeRule.onAllNodes(inStrip("Live now")).assertCountEquals(3)
        stripItem("2").performScrollTo().performClick()
        assertEquals(listOf("2" to "2"), watched)
    }

    @Test
    fun theStripKeepsTickingOffline() {
        val offline = loaded().copy(offline = true, refreshFailed = true)
        var now by mutableStateOf(moment)
        composeRule.setContent {
            LaunchListScreen(offline, false, now, LaunchListSettings(stripNextUp = 3), {}, {})
        }
        assertEquals(true, stripItemTexts("2").contains("T-01:00:00"))
        now = Moment(NOW.plusSeconds(61), elapsedMillis = 5_000)
        composeRule.waitForIdle()
        assertEquals(true, stripItemTexts("2").contains("T-00:58:59"))
    }
}
