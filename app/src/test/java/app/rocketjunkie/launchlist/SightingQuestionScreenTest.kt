package app.rocketjunkie.launchlist

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.visibility.SightingAnswer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the "Did you see it?" question at the top of the list, and what each answer reports. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class SightingQuestionScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val answers = mutableListOf<SightingAnswer>()

    private fun show(question: Boolean) = composeRule.setContent {
        val parsed = parsedFixture()
        LaunchListScreen(
            state = LaunchListState.Loaded(parsed.launches, DataFreshness(parsed.dataAsOf, parsed.serverTime, 5_000, NOW)),
            refreshing = false,
            moment = Moment(NOW, elapsedMillis = 5_000),
            settings = LaunchListSettings(),
            onRefresh = {},
            onOpen = {},
            sightingQuestion = if (question) SightingQuestion(parsed.launches.first { it.id == "9" }) { answers += it } else null,
        )
    }

    @Test
    fun namesTheLaunchAndOffersThreeAnswers() {
        show(question = true)

        composeRule.onNodeWithText("Did you see Recent success?").assertIsDisplayed()
        composeRule.onNodeWithText("Saw it").assertIsDisplayed()
        composeRule.onNodeWithText("Didn't").assertIsDisplayed()
        composeRule.onNodeWithText("Skip").assertIsDisplayed()
    }

    @Test
    fun eachButtonReportsItsAnswer() {
        show(question = true)

        composeRule.onNodeWithText("Saw it").performClick()
        composeRule.onNodeWithText("Didn't").performClick()
        composeRule.onNodeWithText("Skip").performClick()

        assertEquals(listOf(SightingAnswer.Saw, SightingAnswer.DidNot, SightingAnswer.Skipped), answers)
    }

    @Test
    fun noQuestionWhenThereIsNoneToAsk() {
        show(question = false)

        composeRule.onNodeWithText("Did you see", substring = true).assertDoesNotExist()
    }
}
