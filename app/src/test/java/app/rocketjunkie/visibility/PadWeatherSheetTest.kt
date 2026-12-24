package app.rocketjunkie.visibility

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.PadWeather
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the Visibility explanation shows the forecast cloud over the pad, says whose it is, and keeps it apart from the estimate (#16). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class PadWeatherSheetTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun open(weather: PadWeather?) {
        val estimate = estimateVisibility(
            home = GeoPoint(28.4, -80.6),
            pad = GeoPoint(28.56, -80.57),
            targetTime = Instant.parse("2026-12-14T06:00:00Z"),
            targetTimePrecision = "Second",
            skyCoverPercent = null,
        )!!
        composeRule.setContent { ExplainedVisibilityChip("9", estimate, onChangeHome = {}, padWeather = weather) }
        composeRule.onNodeWithTag(VisibilityTags.CHIP_PREFIX + "9").performClick()
    }

    @Test
    fun showsTheCloudOverThePadWithItsSourceAndSaysItIsNotOverTheViewer() {
        open(PadWeather(80, Instant.parse("2026-12-14T06:00:00Z"), "National Weather Service", credit = null))

        composeRule.onNodeWithText("Cloud over the pad").assertIsDisplayed()
        composeRule.onNodeWithText("80%").assertIsDisplayed()
        composeRule.onNodeWithText("Forecast by National Weather Service for", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("not over you", substring = true).assertIsDisplayed()
        // The viewer's own cloud cover is still not known, and the estimate was not changed by the pad's.
        composeRule.onNodeWithText("Not known yet").assertIsDisplayed()
    }

    @Test
    fun showsTheCreditAServiceAsksFor() {
        open(PadWeather(40, Instant.parse("2026-12-14T06:00:00Z"), "MET Norway", credit = "Weather data from MET Norway, CC BY 4.0"))

        composeRule.onNodeWithText("Weather data from MET Norway, CC BY 4.0").assertIsDisplayed()
    }

    @Test
    fun saysNothingOfThePadWithoutAForecast() {
        open(null)

        composeRule.onNodeWithText("Cloud over the pad").assertDoesNotExist()
    }
}
