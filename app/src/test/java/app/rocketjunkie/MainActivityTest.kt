package app.rocketjunkie

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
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
import app.rocketjunkie.launchpage.FakeDetailSource
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import app.rocketjunkie.launchpage.MemoryDetailCache
import app.rocketjunkie.launchpage.detailFresh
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
        waitFor("Hour precision, Go")
        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
        composeRule.onNodeWithText("Updated 12 min ago").assertIsDisplayed()
    }

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun openRow(id: String) {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + id).performClick()
    }

    @Test
    fun tappingARowOpensThatLaunchsPageAndBackReturnsToTheList() {
        openRow("1")
        // The mission summary is only on the page, once the detail has arrived.
        waitFor("A synthetic batch of test satellites.")
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertExists()
    }

    @Test
    fun aScrubChainIsFollowedBothWays() {
        openRow("11")
        waitFor("Next try: ")
        composeRule.onNodeWithText("Next try: ", substring = true).performClick()
        waitFor("Previous try scrubbed Dec")
        composeRule.onNodeWithText("Previous try scrubbed Dec", substring = true).performClick()
        waitFor("This try was scrubbed.")

        // Going back to a page already open does not stack it again: one Back reaches the list.
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithTag(LaunchListTags.ROW_PREFIX + "1").assertExists()
    }
}

/** The app with the network swapped for the fixtures: the backend is unreachable in these tests. */
class FixtureApp : RocketJunkieApp() {
    private val listCache = MemoryCache()

    override fun launchListEnvironment() = LaunchListEnvironment(
        source = FakeSource(fresh("launches-synthetic.json")),
        cache = listCache,
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
    )

    override fun launchPageEnvironment() = LaunchPageEnvironment(
        source = FakeDetailSource(
            "1" to detailFresh("launch-detail-normal.json"),
            "11" to detailFresh("launch-detail-scrubbed.json"),
            "12" to detailFresh("launch-detail-retry.json"),
        ),
        cache = MemoryDetailCache(),
        listCache = listCache,
        settings = { LaunchListSettings() },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(5_000),
    )
}
