package app.rocketjunkie.launchlist

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.VisibilityTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: Visibility as the user sees it on the list (issue #15). Expected strings are literals. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h5000dp") // metric, and tall enough for every row
class LaunchListVisibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** About 18 km from the fixture list's pad, at Cape Canaveral. */
    private val nearThePad = GeoPoint(28.4, -80.6)
    private var homeSettings = 0
    private var opened: String? = null

    private fun show(home: GeoPoint?, fixture: String = "launches-synthetic.json") {
        val parsed = parsedFixture(fixture)
        val state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW))
        composeRule.setContent {
            LaunchListScreen(
                state, refreshing = false, moment = Moment(NOW, 5_000), settings = LaunchListSettings(),
                onRefresh = {}, onOpen = { opened = it }, home = home, onSetHome = { homeSettings++ },
            )
        }
    }

    private fun chip(id: String) = composeRule.onNodeWithTag(VisibilityTags.CHIP_PREFIX + id)

    @Test
    fun eachLaunchAtAKnownHourCarriesAnEstimateAndTheOthersDoNot() {
        show(nearThePad)

        for (id in listOf("1", "2", "8", "12", "13", "16")) {
            chip(id).assertIsDisplayed()
        }
        composeRule.onAllNodes(hasText("Visibility: Possible (estimate)")).assertCountEquals(6)
        for (id in listOf("3", "4", "5", "6", "7", "9", "10", "11", "14", "15")) {
            composeRule.onAllNodesWithTag(VisibilityTags.CHIP_PREFIX + id).assertCountEquals(0)
        }
        composeRule.onAllNodes(hasText("Set your location")).assertCountEquals(0)
    }

    @Test
    fun withoutAHomeOnePromptStandsInForTheChips() {
        show(home = null)

        composeRule.onAllNodes(hasText("Visibility:", substring = true)).assertCountEquals(0)
        composeRule.onNodeWithText("Set your location").performClick()

        assertEquals(1, homeSettings)
    }

    @Test
    fun aListWithNothingToEstimateDoesNotAskForAHome() {
        show(home = null, fixture = "launches-empty.json")

        composeRule.onAllNodes(hasText("Set your location")).assertCountEquals(0)
    }

    @Test
    fun tappingAChipExplainsTheEstimateWithoutOpeningTheLaunch() {
        show(nearThePad)

        chip("1").performClick()

        for (line in listOf(
            "Visibility estimate",
            "An estimate, never a promise.",
            "The pad is about 18 km from your location.",
            "At the target time it will be daylight there.",
            "Cloud cover: not known yet",
            "The pad is within 150 km, but it will be daylight, so this is rated Possible.",
        )) {
            composeRule.onNodeWithText(line).assertIsDisplayed()
        }
        assertEquals(null, opened)
        // The sheet is a separate window, which simulated touches do not reach here: run its click.
        composeRule.onNodeWithText("Change your location").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, homeSettings)
    }

    @Test
    fun theLocationCanBeChangedFromTheTopOfTheList() {
        show(nearThePad)

        composeRule.onNodeWithContentDescription("Your location").performClick()

        assertEquals(1, homeSettings)
    }
}
