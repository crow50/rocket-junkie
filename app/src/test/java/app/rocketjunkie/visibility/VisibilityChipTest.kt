package app.rocketjunkie.visibility

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: the Visibility chip as the user sees it. Expected text is literal, from issue #15. */
@RunWith(RobolectricTestRunner::class)
class VisibilityChipTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsEachLevelLabeledAsAnEstimate() {
        val expected = mapOf(
            Visibility.Likely to "Visibility: Likely (estimate)",
            Visibility.Possible to "Visibility: Possible (estimate)",
            Visibility.Unlikely to "Visibility: Unlikely (estimate)",
        )
        var shown by mutableStateOf(Visibility.Likely)
        composeRule.setContent { VisibilityChip(shown) }

        for ((visibility, text) in expected) {
            shown = visibility
            composeRule.onNodeWithText(text).assertIsDisplayed()
        }
    }

    @Test
    fun noVisibilityShowsNoChip() {
        composeRule.setContent { VisibilityChip(null) }

        composeRule.onNodeWithText("Visibility", substring = true).assertDoesNotExist()
    }
}
