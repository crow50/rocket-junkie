package app.rocketjunkie.ads

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListScreen
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.parsedFixture
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchPageScreen
import app.rocketjunkie.launchpage.LaunchPageState
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: where the list's one ad sits (#21), and that no other screen shows one. The ad is a fake: no Google code runs, and
 * the fixtures are the list's synthetic ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class AdInTheListTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val ad = FakeAd(headline = "Fake Rocket Co: Install the rocket app")

    private fun show(ids: Set<String>? = null, ad: ListAd? = this.ad) {
        val parsed = parsedFixture()
        val state = LaunchListState.Loaded(
            launches = parsed.launches.filter { ids == null || it.id in ids },
            freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW),
            offline = false,
            refreshFailed = false,
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalListAd provides ad) {
                LaunchListScreen(state, refreshing = false, moment = Moment(NOW, elapsedMillis = 5_000), settings = LaunchListSettings(), onRefresh = {}, onOpen = {})
            }
        }
    }

    private fun top(node: androidx.compose.ui.semantics.SemanticsNode) = node.boundsInRoot.top

    private fun rowTops(): List<Float> = composeRule
        .onAllNodes(SemanticsMatcher("a launch row") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(LaunchListTags.ROW_PREFIX) == true })
        .fetchSemanticsNodes().map(::top).sorted()

    private fun adTop() = top(composeRule.onNodeWithTag(AdTags.LIST_AD).fetchSemanticsNode())

    /** The top of the first thing that says [text]: a group's header comes before anything else that mentions it. */
    private fun headerTop(text: String) = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().minOf(::top)

    @Test
    fun theAdIsOneRowDrawnLikeTheListAndMarkedAdWithItsOwnAttribution() {
        show()

        composeRule.onAllNodes(hasTestTag(AdTags.LIST_AD)).assertCountEquals(1)
        composeRule.onNodeWithText("Fake Rocket Co: Install the rocket app").assertExists()
        // Marked as an ad, with the advertiser and a call to action, so it cannot be taken for a Launch.
        composeRule.onAllNodesWithText("Ad").assertCountEquals(1)
        composeRule.onNodeWithText("Fake Advertiser").assertExists()
        composeRule.onNodeWithText("Install").assertExists()
    }

    @Test
    fun itFollowsTheThirdRowOfNextUp_theSpotlightBeingTheFirst() {
        show()

        val rows = rowTops()
        val adAt = adTop()
        assertEquals("rows above the ad: $rows vs $adAt", 3, rows.count { it < adAt })
        // Never above the spotlight or Next up.
        assertTrue(adAt > headerTop("Next up"))
        assertTrue(adAt > rows.first())
        // And never inside the Date TBD group: it is above that group's header.
        assertTrue(adAt < headerTop("Date TBD"))
    }

    @Test
    fun withExactlyThreeRowsInNextUpTheAdFollowsThemAndStaysAboveDateTbd() {
        show(ids = setOf("1", "2", "3", "6", "7"))

        val rows = rowTops()
        val adAt = adTop()
        assertEquals(3, rows.count { it < adAt })
        assertTrue(adAt < headerTop("Date TBD"))
        assertTrue(rows.count { it > adAt } >= 2)
    }

    @Test
    fun withFewerThanThreeRowsInNextUpThereIsNoAd() {
        show(ids = setOf("1", "2", "6", "7"))
        composeRule.onAllNodes(hasTestTag(AdTags.LIST_AD)).assertCountEquals(0)
    }

    @Test
    fun withNoAdTheListHasNoGapAndNoPlaceholder() {
        show(ad = null)
        composeRule.onAllNodes(hasTestTag(AdTags.LIST_AD)).assertCountEquals(0)
        composeRule.onAllNodesWithText("Ad").assertCountEquals(0)
    }

    @Test
    fun theLaunchPageShowsNoAdEvenWhenOneIsAvailable() {
        val response = LaunchDetailJson.parse(fixture("launch-detail-normal.json"), NOW)
        composeRule.setContent {
            CompositionLocalProvider(LocalListAd provides ad) {
                LaunchPageScreen(
                    state = LaunchPageState.Loaded(response.detail, DataFreshness(response.dataAsOf, NOW, fetchedElapsedMillis = 5_000, fetchedWall = NOW)),
                    moment = Moment(NOW, elapsedMillis = 5_000),
                    settings = LaunchListSettings(),
                    onBack = {},
                    onRetry = {},
                    onOpenLaunch = {},
                    sightingQuestion = null,
                )
            }
        }
        composeRule.onAllNodes(hasTestTag(AdTags.LIST_AD)).assertCountEquals(0)
        composeRule.onAllNodesWithText("Fake Rocket Co: Install the rocket app").assertCountEquals(0)
    }
}
