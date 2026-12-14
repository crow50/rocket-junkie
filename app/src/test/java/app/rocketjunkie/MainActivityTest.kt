package app.rocketjunkie

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.FakeSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListTags
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fresh
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: what the user sees when the app launches, with the backend unreachable and the list served
 * from the fixtures instead. Expected strings are literals from the spec.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = FixtureApp::class, qualifiers = "w411dp-h5000dp")
class MainActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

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

/** The app with the network swapped for the fixtures: the backend is unreachable in these tests. */
class FixtureApp : RocketJunkieApp() {
    override fun launchListEnvironment() = LaunchListEnvironment(
        source = FakeSource(fresh("launches-synthetic.json")),
        cache = MemoryCache(),
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
    )
}
