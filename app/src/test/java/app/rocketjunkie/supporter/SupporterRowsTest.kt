package app.rocketjunkie.supporter

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.settings.SettingsScreen
import app.rocketjunkie.settings.SupporterOption
import app.rocketjunkie.theme.ThemeChoice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the two Supporter rows in Settings as the user meets them (#22). The price is whatever Play reported; the words are literals from the spec. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class SupporterRowsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var bought = 0
    private var restored = 0

    private fun show(option: SupporterOption?) = composeRule.setContent {
        SettingsScreen(
            locationSaved = false, onLocation = {}, theme = ThemeChoice.SYSTEM, onTheme = {}, errorReports = null,
            about = AppAbout("2026-12-22 (3f9c2a1)") { null }, privacyPolicyUrl = null, onBack = {},
            supporter = option,
        )
    }

    private fun option(supporter: Boolean = false, price: String? = "£4.99", notice: SupporterNotice? = null, busy: Boolean = false) =
        SupporterOption(supporter, price, notice, busy, onBuy = { bought++ }, onRestore = { restored++ })

    @Test
    fun theBuyRowShowsPlaysPriceAndStartsThePurchase() {
        show(option(price = "€5,49"))

        // The section's heading and the row both say "Support Rocket Junkie"; the row is the one with the price under it.
        composeRule.onAllNodesWithText("Support Rocket Junkie").assertCountEquals(2)
        composeRule.onNodeWithText("Remove the ad for good with a one-time purchase of €5,49. It supports development.")
            .performScrollTo().assertHasClickAction().performClick()
        assertEquals(1, bought)
    }

    @Test
    fun withoutAPriceFromPlayThereIsNothingToTap() {
        show(option(price = null))

        composeRule.onNodeWithText("Not available right now. Try again later.").performScrollTo().assertHasNoClickAction()
        assertEquals(0, bought)
    }

    @Test
    fun restoreStartsTheCheck() {
        show(option())
        composeRule.onNodeWithText("Restore purchase").performScrollTo().performClick()
        assertEquals(1, restored)
    }

    @Test
    fun aSupporterSeesThanksNotAnOfferToBuy() {
        show(option(supporter = true, price = "£4.99"))

        composeRule.onNodeWithText("Supporter").assertExists()
        composeRule.onNodeWithText("Thank you. The ad is removed and stays removed on this phone.").assertExists()
        composeRule.onAllNodesWithText("Remove the ad for good", substring = true).assertCountEquals(0)
        // Restore stays, for a phone that lost it.
        composeRule.onNodeWithText("Restore purchase").assertExists()
    }

    @Test
    fun whileABuyOrRestoreIsRunningNeitherRowCanBeTappedAgain() {
        show(option(busy = true))
        composeRule.onNodeWithText("Remove the ad for good", substring = true).performScrollTo().assertHasNoClickAction()
        composeRule.onNodeWithText("Restore purchase").performScrollTo().assertHasNoClickAction()
    }

    private fun says(notice: SupporterNotice, text: String) {
        show(option(notice = notice))
        composeRule.onNodeWithText(text).performScrollTo().assertExists()
    }

    @Test
    fun theThanksNoticeSaysTheAdIsGone() = says(SupporterNotice.THANKS, "Thank you for supporting Rocket Junkie. The ad is gone.")

    @Test
    fun thePendingNoticeSaysTheAdGoesWhenPlaySaysItIsComplete() =
        says(SupporterNotice.PENDING, "Your payment is still processing. The ad goes when Google Play says it is complete.")

    @Test
    fun theFailedNoticeSaysNothingWasCharged() = says(SupporterNotice.FAILED, "The purchase did not go through. Nothing was charged.")

    @Test
    fun theRestoredNoticeSaysTheAdIsRemoved() = says(SupporterNotice.RESTORED, "Restored. The ad is removed.")

    @Test
    fun theNothingToRestoreNoticeNamesTheGoogleAccount() = says(SupporterNotice.NOTHING_TO_RESTORE, "No purchase to restore on this Google account.")

    @Test
    fun theUnavailableNoticeSaysPlayCouldNotBeReached() = says(SupporterNotice.UNAVAILABLE, "Google Play could not be reached. Try again later.")

    @Test
    fun aBuildWithoutPlayShowsNoSupporterRows() {
        show(null)
        composeRule.onAllNodesWithText("Restore purchase").assertCountEquals(0)
    }

    @Test
    fun noPriceIsWrittenInTheApp() {
        // The price varies by region and is Play's to say: no currency amount in the strings or in the code that draws the rows.
        val amount = Regex("[\\u00a3\\u20ac$\\u00a5]\\s?\\d|\\d\\s?(USD|EUR|GBP)")
        val files = listOf(
            "src/main/res/values/strings.xml",
            "src/main/java/app/rocketjunkie/supporter/Supporter.kt",
            "src/main/java/app/rocketjunkie/supporter/PlayBilling.kt",
            "src/main/java/app/rocketjunkie/settings/SettingsScreen.kt",
        ).map { File(it).takeIf(File::exists) ?: File("app/$it") }
        for (file in files) {
            assertTrue(file.path, file.exists())
            // "%1$s" is the placeholder, not an amount.
            val text = file.readText().replace("%1\$s", "")
            assertFalse("${file.path}: ${amount.find(text)?.value}", amount.containsMatchIn(text))
        }
    }
}
