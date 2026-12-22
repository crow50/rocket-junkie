package app.rocketjunkie.about

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.LaunchListScreen
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: "About" as the user reaches it from the top of the list. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class AboutScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun openAbout(serverCommit: String?) {
        composeRule.setContent {
            LaunchListScreen(
                state = LaunchListState.Loading,
                refreshing = false,
                moment = Moment(NOW, elapsedMillis = 0),
                settings = LaunchListSettings(),
                onRefresh = {},
                onOpen = {},
                about = AppAbout("2026-12-22 (3f9c2a1)") { serverCommit },
            )
        }
        composeRule.onNodeWithContentDescription("Theme and about").performClick()
        composeRule.onNodeWithText("About").performClick()
    }

    @Test
    fun showsThisBuildAndTheServers() {
        openAbout("a359154")

        composeRule.onNodeWithText("Version 2026-12-22 (3f9c2a1)").assertIsDisplayed()
        composeRule.onNodeWithText("Server a359154").assertIsDisplayed()
    }

    @Test
    fun aServerThatCannotSayLeavesTheAppsVersionShowing() {
        openAbout(null)

        composeRule.onNodeWithText("Version 2026-12-22 (3f9c2a1)").assertIsDisplayed()
        composeRule.onNodeWithText("Server: version not available").assertIsDisplayed()
    }
}
