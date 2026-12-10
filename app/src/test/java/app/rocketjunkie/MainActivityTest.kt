package app.rocketjunkie

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: what the user sees when the app launches. Expected strings are literals from the spec. */
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesToPlaceholderScreenShowingTheAppName() {
        composeRule.onNodeWithText("Rocket Junkie").assertIsDisplayed()
    }

    @Test
    fun placeholderScreenSaysItIsAScaffold() {
        composeRule.onNodeWithText("Scaffold build. Real features coming soon.").assertIsDisplayed()
    }
}
