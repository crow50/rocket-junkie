package app.rocketjunkie.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.alerts.QuietHoursSettings
import app.rocketjunkie.telemetry.ErrorReportsOption
import app.rocketjunkie.theme.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: Settings as the user meets it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val changes = mutableListOf<Boolean>()
    private var chosen: ThemeChoice? = null

    private fun show(
        reports: ErrorReportsOption? = ErrorReportsOption(enabled = false) { changes += it },
        serverCommit: String? = "a359154",
        privacyPolicyUrl: String? = null,
        quietHours: QuietHoursOption? = null,
        ownSky: OwnSkyOption? = null,
        watchNotice: WatchNoticeOption? = null,
    ) = composeRule.setContent {
        SettingsScreen(
            locationSaved = false,
            onLocation = {},
            theme = ThemeChoice.SYSTEM,
            onTheme = { chosen = it },
            errorReports = reports,
            about = AppAbout("2026-12-22 (3f9c2a1)") { serverCommit },
            privacyPolicyUrl = privacyPolicyUrl,
            onBack = {},
            quietHours = quietHours,
            ownSky = ownSky,
            watchNotice = watchNotice,
        )
    }

    @Test
    fun theWatchNoticeRowSaysWhatWasChosenAndOffersToShowTheNoticeAgain() {
        var forgotten = 0
        show(watchNotice = WatchNoticeOption(app.rocketjunkie.watch.WatchChoice.OPEN_IN_YOUTUBE) { forgotten++ })

        composeRule.onNodeWithText("You chose Open in YouTube. Videos open outside the app.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Show the notice again").performScrollTo().performClick()
        assertEquals(1, forgotten)
    }

    @Test
    fun beforeAnyAnswerTheWatchNoticeRowOffersNothingToForget() {
        show(watchNotice = WatchNoticeOption(null) {})

        composeRule.onNodeWithText("Shown before the first video plays in the app.").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Show the notice again").assertCountEquals(0)
    }

    @Test
    fun theThemeCanBeChosen() {
        show()

        composeRule.onNodeWithText("Match system").assertIsSelected()
        composeRule.onNodeWithText("Dark").performScrollTo().performClick()

        assertEquals(ThemeChoice.DARK, chosen)
    }

    @Test
    fun pickingTheThemeAlreadyChosenIsNotAChange() {
        show()

        composeRule.onNodeWithText("Match system").performScrollTo().performClick()

        assertNull(chosen)
    }

    @Test
    fun quietHoursShowTheWindowAndTheirTwoSwitchesAndReportEachChange() {
        val changed = mutableListOf<QuietHoursSettings>()
        show(quietHours = QuietHoursOption(QuietHoursSettings()) { changed += it })

        composeRule.onNodeWithText("Quiet hours").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("From").assertIsDisplayed()
        composeRule.onNodeWithText("Until").assertIsDisplayed()
        composeRule.onNodeWithText("Still alert for launches I could see").performScrollTo().performClick()
        composeRule.onNodeWithText("Hold alerts at night").performScrollTo().performClick()

        assertEquals(listOf(QuietHoursSettings(visibleOverride = false), QuietHoursSettings(enabled = false)), changed)
    }

    @Test
    fun switchedOffQuietHoursHideTheWindowAndTheOverride() {
        show(quietHours = QuietHoursOption(QuietHoursSettings(enabled = false)) {})

        composeRule.onNodeWithText("Hold alerts at night").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("From").assertCountEquals(0)
        composeRule.onAllNodesWithText("Still alert for launches I could see").assertCountEquals(0)
    }

    @Test
    fun weatherWhereYouAreIsOffAndTurningItOnFirstSaysWhatItRevealsAndNeedsAYes() {
        val changes = mutableListOf<Boolean>()
        show(ownSky = OwnSkyOption(enabled = false) { changes += it })

        composeRule.onNodeWithText("Weather where you are").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Use the forecast for your area").performScrollTo().performClick()

        // Nothing changed yet: the dialog says what is sent and to whom.
        assertEquals(emptyList<Boolean>(), changes)
        composeRule.onNodeWithText("Send your area to a weather service?").assertIsDisplayed()
        composeRule.onNodeWithText("rounded to about 11 km", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("IP address", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Nothing goes to us.", substring = true).assertIsDisplayed()

        composeRule.onNodeWithText("Turn on").performClick()
        assertEquals(listOf(true), changes)
    }

    @Test
    fun cancellingTheWeatherDialogLeavesItOff() {
        val changes = mutableListOf<Boolean>()
        show(ownSky = OwnSkyOption(enabled = false) { changes += it })
        composeRule.onNodeWithText("Use the forecast for your area").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        assertEquals(emptyList<Boolean>(), changes)
        composeRule.onAllNodesWithText("Send your area to a weather service?").assertCountEquals(0)
    }

    @Test
    fun turningWeatherWhereYouAreOffNeedsNoQuestion() {
        val changes = mutableListOf<Boolean>()
        show(ownSky = OwnSkyOption(enabled = true) { changes += it })

        composeRule.onNodeWithText("Use the forecast for your area").performScrollTo().performClick()

        assertEquals(listOf(false), changes)
        composeRule.onAllNodesWithText("Send your area to a weather service?").assertCountEquals(0)
    }

    @Test
    fun theReportsSwitchIsOffAndReadWithItsLabel() {
        show()

        composeRule.onNode(isToggleable()).assertIsOff()
        assertEquals(emptyList<Boolean>(), changes)
        composeRule.onNodeWithText("Send crash reports and usage").performScrollTo().performClick()
        assertEquals(listOf(true), changes)
    }

    @Test
    fun whatIsSentAndWhatIsNotIsOneTapAway() {
        show()

        composeRule.onAllNodesWithText("never holds your exact location", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("What is sent and what is not").performScrollTo().performClick()

        composeRule.onNodeWithText("your phone's model and Android version", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("sends usage events while you use the app", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("never holds your exact location", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aBuildThatCannotSendReportsShowsNoSwitch() {
        show(reports = null)

        composeRule.onAllNodesWithText("Send crash reports and usage").assertCountEquals(0)
    }

    @Test
    fun aPolicyThatIsNotPublishedSaysSoAndLeadsNowhere() {
        show()

        composeRule.onNodeWithText("Not published yet").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Privacy policy").assertHasNoClickAction()
    }

    @Test
    fun showsThisBuildAndTheServers() {
        show()

        composeRule.onNodeWithText("Version 2026-12-22 (3f9c2a1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Server a359154").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aServerThatCannotSayLeavesTheAppsVersionShowing() {
        show(serverCommit = null)

        composeRule.onNodeWithText("Version 2026-12-22 (3f9c2a1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Server: version not available").performScrollTo().assertIsDisplayed()
    }
}
