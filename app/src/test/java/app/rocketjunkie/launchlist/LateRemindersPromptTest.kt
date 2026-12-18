package app.rocketjunkie.launchlist

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the notice that reminders may be late, and what its two controls do. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class LateRemindersPromptTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val taps = mutableListOf<String>()

    private fun show(notice: LateReminders?, header: (() -> Unit)? = null) = composeRule.setContent {
        val parsed = parsedFixture()
        LaunchListScreen(
            state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
            refreshing = false,
            moment = Moment(NOW, elapsedMillis = 5_000),
            settings = LaunchListSettings(),
            onRefresh = {},
            onOpen = {},
            lateReminders = notice,
            onAllowExactReminders = header,
        )
    }

    @Test
    fun sayingHowLateRemindersCanBeAndOfferingTheSwitch() {
        show(LateReminders(onAllow = { taps += "allow" }, onDismiss = { taps += "dismiss" }))

        composeRule.onNodeWithText("Reminders can be late").assertIsDisplayed()
        composeRule.onNodeWithText("Allow alarms and reminders for exact times", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Reminders can be late").performClick()

        assertEquals(listOf("allow"), taps)
    }

    @Test
    fun notNowDismissesWithoutOpeningSettings() {
        show(LateReminders(onAllow = { taps += "allow" }, onDismiss = { taps += "dismiss" }))

        composeRule.onNodeWithText("Not now").performClick()

        assertEquals(listOf("dismiss"), taps)
    }

    @Test
    fun noNoticeWhenThereIsNothingToSay() {
        show(null)

        composeRule.onNodeWithText("Hour precision, Go").assertIsDisplayed()
        composeRule.onAllNodesWithText("Reminders can be late").assertCountEquals(0)
    }

    /** What is left once "Not now" has hidden the notice: a way to turn exact reminders on later. */
    @Test
    fun theHeaderAlwaysOffersExactRemindersWhileTheyAreOff() {
        show(notice = null, header = { taps += "allow" })

        composeRule.onNodeWithContentDescription("Allow exact reminders").performClick()

        assertEquals(listOf("allow"), taps)
    }

    @Test
    fun noHeaderButtonOnceTheyAreOn() {
        show(notice = null, header = null)

        composeRule.onAllNodesWithContentDescription("Allow exact reminders").assertCountEquals(0)
    }
}
