package app.rocketjunkie.supporter

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.FixtureApp
import app.rocketjunkie.MainActivity
import app.rocketjunkie.ads.SharedPreferencesAdsRemoved
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seam: the Supporter pack through the real activity (#22): Play is asked when the app starts, and Settings buys and restores. Play is a fake. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FixtureApp::class, qualifiers = "w411dp-h5000dp")
class SupporterInTheAppTest {
    private val app = ApplicationProvider.getApplicationContext<FixtureApp>()
    private val flag = SharedPreferencesAdsRemoved(app)

    // The activity is started by each test, after it has said what Play owns.
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    private fun launch(owns: List<OwnedPurchase>, price: String? = "\u00a34.99") {
        app.billing.query = OwnedQuery.Reached(owns)
        app.billing.priceText = price
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    // A screen left up keeps its animations running and stops every later Compose test in the same JVM from going idle.
    @After
    fun closeTheScreen() {
        scenario?.close()
    }

    private val bought = OwnedPurchase(SUPPORTER_PRODUCT_ID, "tok", PurchaseState.PURCHASED, true)

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theAppAsksPlayWhenItStartsAndAReinstalledSupporterHasTheirFlagBack() {
        launch(listOf(bought))
        composeRule.waitUntil(5_000) { flag.adsRemoved }

        assertTrue(app.billing.ownedCalls >= 1)
        assertTrue(app.adsRemoved.adsRemoved)
    }

    @Test
    fun settingsShowsPlaysPriceAndRestoreAndBuyingRemovesTheAds() {
        // A phone that owns nothing yet.
        launch(emptyList())
        app.billing.buyResult = BuyResult.Purchased(OwnedPurchase(SUPPORTER_PRODUCT_ID, "tok-new", PurchaseState.PURCHASED, false))

        composeRule.onNodeWithContentDescription("Settings").performClick()
        val offer = "Remove the ad for good with a one-time purchase of £4.99. It supports development."
        waitFor(offer)
        composeRule.onNodeWithText("Restore purchase").performScrollTo()

        composeRule.onNodeWithText(offer).performScrollTo().performClick()
        waitFor("Thank you for supporting Rocket Junkie. The ad is gone.")

        assertEquals(1, app.billing.buyCalls)
        assertEquals(listOf("tok-new"), app.billing.acknowledged)
        assertTrue(flag.adsRemoved)
        composeRule.onNodeWithText("Thank you. The ad is removed and stays removed on this phone.").assertExists()
    }

    @Test
    fun noPriceFromPlayMeansNoOfferToTap() {
        launch(emptyList(), price = null)

        composeRule.onNodeWithContentDescription("Settings").performClick()
        waitFor("Not available right now. Try again later.")

        assertFalse(flag.adsRemoved)
        assertEquals(0, app.billing.buyCalls)
    }
}
