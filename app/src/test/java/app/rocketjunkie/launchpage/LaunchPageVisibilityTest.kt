package app.rocketjunkie.launchpage

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.VisibilitySnapshot
import app.rocketjunkie.visibility.VisibilityTags
import app.rocketjunkie.visibility.VisibilityUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: Visibility as the user sees it on a Launch page (issue #15). Expected strings are literals. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h5000dp")
class LaunchPageVisibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val nearThePad = GeoPoint(28.4, -80.6)
    private var homeSettings = 0

    private fun show(name: String, home: GeoPoint?) {
        val response = LaunchDetailJson.parse(fixture(name), NOW)
        val state = LaunchPageState.Loaded(response.detail, DataFreshness(response.dataAsOf, NOW, 5_000, NOW))
        composeRule.setContent {
            LaunchPageScreen(
                state = state, moment = Moment(NOW, 5_000), settings = LaunchListSettings(),
                onBack = {}, onRetry = {}, onOpenLaunch = {},
                visibility = VisibilityUi(VisibilitySnapshot(home), onSetHome = { homeSettings++ }),
            )
        }
    }

    @Test
    fun thePageShowsTheEstimateAndExplainsItOnATap() {
        show("launch-detail-normal.json", nearThePad)

        composeRule.onNodeWithText("Possibly visible · estimate").assertIsDisplayed()
        composeRule.onNodeWithTag(VisibilityTags.CHIP_PREFIX + "1").performClick()

        composeRule.onNodeWithText("An estimate, never a promise.").assertIsDisplayed()
        composeRule.onNode(hasText("Distance to pad") and hasText("18 km")).assertIsDisplayed()
    }

    @Test
    fun withoutAHomeThePageAsksForOne() {
        show("launch-detail-normal.json", home = null)

        composeRule.onAllNodes(hasText("· estimate", substring = true)).assertCountEquals(0)
        composeRule.onNodeWithText("Set your location").performClick()

        assertEquals(1, homeSettings)
    }

    @Test
    fun aDateTbdLaunchHasNeitherAChipNorAPrompt() = showsNoVisibility("launch-detail-date-tbd.json", home = null)

    @Test
    fun aTimeTbdLaunchHasNeitherAChipNorAPrompt() = showsNoVisibility("launch-detail-time-tbd.json", home = null)

    @Test
    fun aScrubbedTryHasNoEstimate() = showsNoVisibility("launch-detail-scrubbed.json", nearThePad)

    private fun showsNoVisibility(name: String, home: GeoPoint?) {
        show(name, home)

        composeRule.onAllNodes(hasText("· estimate", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("Set your location")).assertCountEquals(0)
    }
}
