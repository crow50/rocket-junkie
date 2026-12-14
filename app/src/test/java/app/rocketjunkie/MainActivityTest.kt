package app.rocketjunkie

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.FakeSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListGraph
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fresh
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: what the user sees when the app launches, with the backend unreachable and the list served
 * from the fixtures instead. Expected strings are literals from the spec.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h5000dp")
class MainActivityTest {
    /** Swaps the network for the fixtures. Runs before the activity starts, which reads it. */
    private val fixtures = object : ExternalResource() {
        private var original = LaunchListGraph.environmentFactory

        override fun before() {
            original = LaunchListGraph.environmentFactory
            LaunchListGraph.environmentFactory = {
                LaunchListEnvironment(
                    source = FakeSource(fresh("launches-synthetic.json")),
                    cache = MemoryCache(),
                    settings = { LaunchListSettings() },
                    wallClock = MutableClock(NOW),
                    elapsedRealtime = MutableElapsed(5_000),
                )
            }
        }

        override fun after() {
            LaunchListGraph.environmentFactory = original
        }
    }

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fixtures).around(composeRule)

    @Test
    fun launchesToTheLaunchListShowingTheAppName() {
        composeRule.onNodeWithText("Rocket Junkie").assertIsDisplayed()
    }

    @Test
    fun theListLoadsFromTheFixturesAndShowsItsAge() {
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTextCount("Hour precision, Go") > 0 }
        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
        composeRule.onNodeWithText("Updated 12 min ago").assertIsDisplayed()
    }

    @Test
    fun tappingARowOpensThePlaceholderWithTheLaunchId() {
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTextCount("Hour precision, Go") > 0 }
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").performClick()
        composeRule.onNodeWithText("Launch 1").assertIsDisplayed()
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
