package app.rocketjunkie

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.launches.ApiDocExamples
import app.rocketjunkie.launches.LaunchListCache
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: what the user sees when the app opens. Tests run with the default API base URL, which can
 * never be reached, so they run against fixtures: the docs/api.md example saved on the phone as the
 * last good response. Expected strings are literals.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class MainActivityTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun close() {
        scenario?.close()
    }

    private fun open() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun waitFor(text: String) {
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun opensOnTheLaunchListTitledWithTheAppName() {
        open()

        composeRule.onNodeWithText("Rocket Junkie").assertIsDisplayed()
    }

    @Test
    fun withTheBackendUnreachableShowsTheSavedLaunchesAsOffline() {
        LaunchListCache(ApplicationProvider.getApplicationContext())
            .save(ApiDocExamples.body("/launches"), etag = "\"fixture\"")
        open()

        waitFor("You're offline. Showing saved launches.")
        composeRule.onNodeWithText("Falcon 9 Block 5 | Starlink Group 12-1").assertIsDisplayed()
        composeRule.onNodeWithText("Date TBD").assertIsDisplayed()
    }

    @Test
    fun withTheBackendUnreachableAndNothingSavedSaysItIsOffline() {
        open()

        waitFor("You're offline. Launches will appear once you're connected.")
    }
}
