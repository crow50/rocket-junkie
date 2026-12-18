package app.rocketjunkie.visibility

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the Visibility explanation says when the distances were tuned and by how much, and can reset them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class TunedExplanationTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val resets = mutableListOf<String>()

    private fun open(config: VisibilityConfig) {
        val estimate = estimateVisibility(
            home = GeoPoint(28.4, -80.6),
            pad = GeoPoint(28.56, -80.57),
            targetTime = Instant.parse("2026-12-14T06:00:00Z"),
            targetTimePrecision = "Second",
            skyCoverPercent = null,
            config = config,
        )!!
        composeRule.setContent {
            ExplainedVisibilityChip("9", estimate, onChangeHome = {}, onResetTuning = { resets += "reset" })
        }
        composeRule.onNodeWithTag(VisibilityTags.CHIP_PREFIX + "9").performClick()
    }

    @Test
    fun saysHowMuchWiderTheDistancesAreAfterSawItAnswers() {
        open(VisibilityTuning.config(List(2) { Sighting("a$it", SightingAnswer.Saw) }))

        composeRule.onNodeWithText("Distances tuned from what you saw: 10% wider.", substring = true).assertIsDisplayed()
    }

    @Test
    fun saysHowMuchNarrowerAfterDidntAnswers() {
        open(VisibilityTuning.config(List(3) { Sighting("a$it", SightingAnswer.DidNot) }))

        composeRule.onNodeWithText("Distances tuned from what you saw: 15% narrower.", substring = true).assertIsDisplayed()
    }

    @Test
    fun saysNothingOfTuningWhenThereIsNone() {
        open(VisibilityConfig.Default)

        composeRule.onNodeWithText("tuned", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Reset", substring = true).assertDoesNotExist()
    }

    @Test
    fun offersAResetWhenTunedAndReportsIt() {
        open(VisibilityTuning.config(listOf(Sighting("a", SightingAnswer.Saw))))

        // The sheet is a separate window, which simulated touches do not reach here: run its click.
        composeRule.onNodeWithText("Reset the distances", substring = true).performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf("reset"), resets)
    }
}
