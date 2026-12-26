package app.rocketjunkie.supporter

import android.app.Activity
import app.rocketjunkie.ads.AdSlotState
import app.rocketjunkie.ads.AdsController
import app.rocketjunkie.ads.FakeAd
import app.rocketjunkie.ads.FakeConsent
import app.rocketjunkie.ads.FakeRemoved
import app.rocketjunkie.ads.FakeSource
import app.rocketjunkie.ads.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * A Play that is a list: what it says is owned, what a purchase sheet would answer, and every acknowledgement it was asked for.
 * No Play code runs.
 */
class FakeBilling(
    var query: OwnedQuery = OwnedQuery.Reached(emptyList()),
    var priceText: String? = "£4.99",
    var buyResult: BuyResult = BuyResult.Cancelled,
    var acknowledgeWorks: Boolean = true,
) : BillingGateway {
    val acknowledged = mutableListOf<String>()
    var ownedCalls = 0
    var buyCalls = 0

    override suspend fun owned(): OwnedQuery {
        ownedCalls++
        return query
    }

    override suspend fun price() = priceText

    override suspend fun buy(activity: Activity): BuyResult {
        buyCalls++
        return buyResult
    }

    override suspend fun acknowledge(token: String): Boolean {
        acknowledged += token
        return acknowledgeWorks
    }
}

private fun purchase(state: PurchaseState = PurchaseState.PURCHASED, acknowledged: Boolean = true, product: String = SUPPORTER_PRODUCT_ID, token: String = "tok-1") =
    OwnedPurchase(product, token, state, acknowledged)

private fun owns(vararg purchases: OwnedPurchase) = OwnedQuery.Reached(purchases.toList())

/** Seam: the Supporter pack's entitlement (#22): the flag follows what Play says, and a failed ask never turns ads on. */
@RunWith(RobolectricTestRunner::class)
class SupporterControllerTest {
    private val flag = FakeRemoved()
    private var removedCalls = 0

    private fun controller(billing: FakeBilling) =
        SupporterController(billing, adsRemoved = { flag.adsRemoved }, setAdsRemoved = { flag.adsRemoved = it }, onRemoved = { removedCalls++ })

    // The activity is only handed to the gateway, which is fake.
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()

    @Test
    fun aCompletedPurchaseRemovesTheAdsAtOnceAndIsAcknowledgedAtOnce() = runTest {
        val billing = FakeBilling(buyResult = BuyResult.Purchased(purchase(acknowledged = false)))
        val supporter = controller(billing)

        supporter.buy(activity)

        assertTrue(flag.adsRemoved)
        assertEquals(1, removedCalls)
        assertEquals(listOf("tok-1"), billing.acknowledged)
        assertTrue(supporter.state.value.supporter)
        assertEquals(SupporterNotice.THANKS, supporter.state.value.notice)
        assertFalse(supporter.state.value.busy)
    }

    @Test
    fun aPurchaseAlreadyAcknowledgedIsNotAcknowledgedAgain() = runTest {
        val billing = FakeBilling(buyResult = BuyResult.Purchased(purchase(acknowledged = true)))
        controller(billing).buy(activity)
        assertTrue(billing.acknowledged.isEmpty())
    }

    @Test
    fun aPurchaseThatWasNeverAcknowledgedIsAcknowledgedOnTheNextStart() = runTest {
        // The app was closed between the purchase and the acknowledgement, or Play said no then.
        val billing = FakeBilling(query = owns(purchase(acknowledged = false)))
        val supporter = controller(billing)

        supporter.refresh()

        assertTrue(flag.adsRemoved)
        assertEquals(listOf("tok-1"), billing.acknowledged)
    }

    @Test
    fun anAcknowledgementThatFailsKeepsTheAdsRemovedAndIsTriedAgainAtTheNextCheck() = runTest {
        val billing = FakeBilling(query = owns(purchase(acknowledged = false)), acknowledgeWorks = false)
        val supporter = controller(billing)

        supporter.refresh()
        supporter.refresh()

        assertTrue(flag.adsRemoved)
        assertEquals(listOf("tok-1", "tok-1"), billing.acknowledged)
    }

    @Test
    fun aFreshInstallGetsTheSupporterBackWithNoActionAndRestoreSaysSo() = runTest {
        val billing = FakeBilling(query = owns(purchase()))
        val start = controller(billing)
        start.refresh()
        assertTrue(flag.adsRemoved)

        // The same on demand, on another fresh install: the row says it was restored.
        flag.adsRemoved = false
        val restore = controller(billing)
        restore.restore()
        assertTrue(flag.adsRemoved)
        assertEquals(SupporterNotice.RESTORED, restore.state.value.notice)
    }

    @Test
    fun restoreWithNothingBoughtSaysThereIsNothingToRestoreAndRemovesNothing() = runTest {
        val supporter = controller(FakeBilling())
        supporter.restore()
        assertFalse(flag.adsRemoved)
        assertEquals(SupporterNotice.NOTHING_TO_RESTORE, supporter.state.value.notice)
    }

    @Test
    fun restoreWhenAlreadyASupporterJustThanks() = runTest {
        flag.adsRemoved = true
        val supporter = controller(FakeBilling(query = owns(purchase())))
        supporter.restore()
        assertTrue(flag.adsRemoved)
        assertEquals(SupporterNotice.THANKS, supporter.state.value.notice)
    }

    @Test
    fun aRefundDropsTheFlagAtTheNextCheck() = runTest {
        flag.adsRemoved = true
        val billing = FakeBilling(query = OwnedQuery.Reached(emptyList()))
        val supporter = controller(billing)

        supporter.refresh()

        assertFalse(flag.adsRemoved)
        assertFalse(supporter.state.value.supporter)
    }

    @Test
    fun aPendingPurchaseRemovesNothingAndSaysItIsProcessing() = runTest {
        val billing = FakeBilling(buyResult = BuyResult.Pending, query = owns(purchase(state = PurchaseState.PENDING, acknowledged = false)))
        val supporter = controller(billing)

        supporter.buy(activity)
        assertFalse(flag.adsRemoved)
        assertEquals(SupporterNotice.PENDING, supporter.state.value.notice)

        // And at a later start, while it is still pending, and nothing is acknowledged: Play wants that only once it completed.
        supporter.refresh()
        assertFalse(flag.adsRemoved)
        assertTrue(billing.acknowledged.isEmpty())

        // When Play says it completed, the next check removes the ads.
        billing.query = owns(purchase(acknowledged = false))
        supporter.refresh()
        assertTrue(flag.adsRemoved)
        assertEquals(listOf("tok-1"), billing.acknowledged)
    }

    @Test
    fun playBeingUnreachableAtStartLeavesTheFlagAsItWas() = runTest {
        val billing = FakeBilling(query = OwnedQuery.Unreachable)

        // A Supporter offline keeps the ads off: a failed check is never "owns nothing".
        flag.adsRemoved = true
        controller(billing).refresh()
        assertTrue(flag.adsRemoved)

        // And a non-Supporter is not made one.
        flag.adsRemoved = false
        controller(billing).refresh()
        assertFalse(flag.adsRemoved)
    }

    @Test
    fun restoreWhilePlayIsUnreachableSaysSoAndChangesNothing() = runTest {
        flag.adsRemoved = true
        val supporter = controller(FakeBilling(query = OwnedQuery.Unreachable))
        supporter.restore()
        assertTrue(flag.adsRemoved)
        assertEquals(SupporterNotice.UNAVAILABLE, supporter.state.value.notice)
    }

    @Test
    fun aCancelledPurchaseChangesNothingAndSaysNothing() = runTest {
        val supporter = controller(FakeBilling(buyResult = BuyResult.Cancelled))
        supporter.buy(activity)
        assertFalse(flag.adsRemoved)
        assertNull(supporter.state.value.notice)
        assertFalse(supporter.state.value.busy)
    }

    @Test
    fun aPurchaseThatFailedSaysNothingWasCharged() = runTest {
        val supporter = controller(FakeBilling(buyResult = BuyResult.Failed))
        supporter.buy(activity)
        assertFalse(flag.adsRemoved)
        assertEquals(SupporterNotice.FAILED, supporter.state.value.notice)
    }

    @Test
    fun playSayingItIsAlreadyOwnedReadsWhatIsOwnedAndRestores() = runTest {
        val billing = FakeBilling(buyResult = BuyResult.AlreadyOwned, query = owns(purchase()))
        val supporter = controller(billing)
        supporter.buy(activity)
        assertTrue(flag.adsRemoved)
        assertEquals(SupporterNotice.RESTORED, supporter.state.value.notice)
    }

    @Test
    fun someOtherProductIsNotTheSupporterPack() = runTest {
        val supporter = controller(FakeBilling(query = owns(purchase(product = "something_else"))))
        supporter.refresh()
        assertFalse(flag.adsRemoved)
    }

    @Test
    fun thePriceIsPlaysAndIsNullWhenPlayHasNone() = runTest {
        val billing = FakeBilling(priceText = "€5,49")
        val supporter = controller(billing)
        assertNull(supporter.state.value.price)
        supporter.loadPrice()
        assertEquals("€5,49", supporter.state.value.price)

        billing.priceText = null
        supporter.loadPrice()
        assertNull(supporter.state.value.price)
    }

    // The ad, with the Supporter pack in front of it (#21, #22).

    private fun TestScope.ads(source: FakeSource) =
        AdsController(flag, source, CoroutineScope(StandardTestDispatcher(testScheduler) + Job()))

    @Test
    fun aReinstalledSupporterNeverStartsTheConsentFormOrTheSdk() = runTest {
        val log = Log()
        val supporter = controller(FakeBilling(query = owns(purchase())))
        val ads = ads(FakeSource(log))

        // The order MainActivity uses: Play first, then the ad.
        supporter.refresh()
        ads.start(FakeConsent(log))
        advanceUntilIdle()

        assertTrue(log.calls.isEmpty())
        assertEquals(AdSlotState.Hidden, ads.state.value)
    }

    @Test
    fun aNonSupporterGetsTheAdAfterTheCheck() = runTest {
        val log = Log()
        val supporter = controller(FakeBilling())
        val ads = ads(FakeSource(log))

        supporter.refresh()
        ads.start(FakeConsent(log))
        advanceUntilIdle()

        assertEquals(listOf("consent", "initialize", "load"), log.calls)
        assertTrue(ads.state.value is AdSlotState.Ready)
    }

    @Test
    fun buyingWhileTheAdIsShowingTakesItOffTheScreenAtOnceAndDestroysIt() = runTest {
        val log = Log()
        val ad = FakeAd()
        val ads = ads(FakeSource(log, ad = ad))
        ads.start(FakeConsent(log))
        advanceUntilIdle()
        assertTrue(ads.state.value is AdSlotState.Ready)

        val supporter = SupporterController(
            FakeBilling(buyResult = BuyResult.Purchased(purchase())),
            adsRemoved = { flag.adsRemoved }, setAdsRemoved = { flag.adsRemoved = it }, onRemoved = ads::remove,
        )
        supporter.buy(activity)

        assertEquals(AdSlotState.Hidden, ads.state.value)
        assertTrue(ad.destroyed)
    }
}
