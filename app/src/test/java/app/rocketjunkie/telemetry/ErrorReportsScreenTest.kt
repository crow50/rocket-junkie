package app.rocketjunkie.telemetry

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListScreen
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.parsedFixture
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the opt-in for crash reports as the user meets it at the top of the list. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class ErrorReportsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val changes = mutableListOf<Boolean>()

    private fun show(option: ErrorReportsOption?) = composeRule.setContent {
        val parsed = parsedFixture()
        LaunchListScreen(
            state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
            refreshing = false,
            moment = Moment(NOW, elapsedMillis = 5_000),
            settings = LaunchListSettings(),
            onRefresh = {},
            onOpen = {},
            errorReports = option,
        )
    }

    @Test
    fun aBuildThatCannotSendReportsShowsNoControl() {
        show(null)

        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Crash reports and usage").assertCountEquals(0)
    }

    @Test
    fun sayingWhatAReportHoldsAndDoesNotBeforeAnythingIsSwitchedOn() {
        show(ErrorReportsOption(enabled = false) { changes += it })

        composeRule.onNodeWithContentDescription("Crash reports and usage").performClick()

        composeRule.onNodeWithText("Off unless you turn it on", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("your phone's model and Android version", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("counts a few things that happen", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("never holds your location", substring = true).assertIsDisplayed()
        composeRule.onNode(isToggleable()).assertIsOff()
        assertEquals(emptyList<Boolean>(), changes)
    }

    @Test
    fun theSwitchIsTheOnlyWayItGetsTurnedOn() {
        show(ErrorReportsOption(enabled = false) { changes += it })
        composeRule.onNodeWithContentDescription("Crash reports and usage").performClick()

        // As elsewhere in these tests, a click inside a sheet goes through its semantics.
        composeRule.onNode(isToggleable()).performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(true), changes)
    }
}
