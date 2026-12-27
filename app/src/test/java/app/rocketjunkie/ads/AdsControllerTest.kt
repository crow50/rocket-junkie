package app.rocketjunkie.ads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fake ad. */
class FakeAd(override val headline: String = "Fake Rocket Co", override val body: String? = "A body", override val advertiser: String? = "Fake Advertiser", override val callToAction: String? = "Install") : ListAd {
    var destroyed = false
    override fun destroy() {
        destroyed = true
    }
}

/** What the SDK and the consent form were asked, in order, so the order itself can be tested. */
class Log {
    val calls = mutableListOf<String>()
}

class FakeConsent(private val log: Log, var allow: Boolean = true, override val privacyOptionsRequired: Boolean = false, private val beforeAnswer: () -> Unit = {}) : AdConsent {
    override suspend fun gather(): Boolean {
        log.calls += "consent"
        beforeAnswer()
        return allow
    }

    override fun showPrivacyOptions() {
        log.calls += "privacy-options"
    }
}

class FakeSource(private val log: Log, var ad: ListAd? = FakeAd(), var failsWith: Exception? = null) : NativeAdSource {
    override suspend fun initialize() {
        log.calls += "initialize"
    }

    override suspend fun load(): ListAd? {
        log.calls += "load"
        failsWith?.let { throw it }
        return ad
    }
}

class FakeRemoved(override var adsRemoved: Boolean = false) : AdsRemovedStore

/** Seam: when the list's ad is asked for (#21, #22). No Google code runs. */
class AdsControllerTest {
    private val log = Log()

    private fun TestScope.controller(removed: FakeRemoved = FakeRemoved(), source: FakeSource = FakeSource(log)) =
        AdsController(removed, source, CoroutineScope(StandardTestDispatcher(testScheduler) + Job()))

    // A debug build shows no ad: nothing of Google runs, and the slot stays hidden.
    @Test
    fun aDisabledControllerRunsNoConsentFormNoSdkAndAsksForNoAd() = runTest {
        val ads = AdsController(FakeRemoved(), FakeSource(log), CoroutineScope(StandardTestDispatcher(testScheduler) + Job()), enabled = false)

        ads.start(FakeConsent(log))
        advanceUntilIdle()

        assertEquals(emptyList<String>(), log.calls)
        assertEquals(AdSlotState.Hidden, ads.state.value)
    }

    @Test
    fun anAdIsAskedForOnlyAfterTheConsentFlowHasRunAndAllowedIt() = runTest {
        val ads = controller()
        assertEquals(AdSlotState.Hidden, ads.state.value)

        ads.start(FakeConsent(log))
        advanceUntilIdle()

        assertEquals(listOf("consent", "initialize", "load"), log.calls)
        assertTrue(ads.state.value is AdSlotState.Ready)
    }

    @Test
    fun withoutConsentTheSdkIsNeverStartedAndNoAdIsRequested() = runTest {
        val ads = controller()

        ads.start(FakeConsent(log, allow = false))
        advanceUntilIdle()

        assertEquals(listOf("consent"), log.calls)
        assertEquals(AdSlotState.Hidden, ads.state.value)
    }

    @Test
    fun whenTheAdsAreRemovedNeitherTheConsentFormNorTheSdkIsStarted() = runTest {
        val ads = controller(removed = FakeRemoved(adsRemoved = true))

        ads.start(FakeConsent(log))
        advanceUntilIdle()

        assertEquals(emptyList<String>(), log.calls)
        assertEquals(AdSlotState.Hidden, ads.state.value)
    }

    @Test
    fun ifTheAdsAreRemovedWhileTheFormIsUpNoAdIsRequested() = runTest {
        val removed = FakeRemoved()
        val ads = controller(removed = removed)

        ads.start(FakeConsent(log, beforeAnswer = { removed.adsRemoved = true }))
        advanceUntilIdle()

        assertEquals(listOf("consent", "initialize"), log.calls)
        assertEquals(AdSlotState.Hidden, ads.state.value)
    }

    @Test
    fun anAdThatDoesNotLoadOrAnSdkThatFailsLeavesNoAdAndNoFailure() = runTest {
        val none = controller(source = FakeSource(log, ad = null))
        none.start(FakeConsent(log))
        advanceUntilIdle()
        assertEquals(AdSlotState.Hidden, none.state.value)

        val broken = controller(source = FakeSource(log, failsWith = IllegalStateException("no play services")))
        broken.start(FakeConsent(log))
        advanceUntilIdle()
        assertEquals(AdSlotState.Hidden, broken.state.value)
    }

    @Test
    fun startingAgainDoesNotAskAgain() = runTest {
        val ads = controller()
        ads.start(FakeConsent(log))
        ads.start(FakeConsent(log))
        advanceUntilIdle()
        assertEquals(listOf("consent", "initialize", "load"), log.calls)
    }

    @Test
    fun removingTheAdTakesItAwayAtOnceAndReleasesIt() = runTest {
        val ad = FakeAd()
        val ads = controller(source = FakeSource(log, ad = ad))
        ads.start(FakeConsent(log))
        advanceUntilIdle()
        assertEquals(AdSlotState.Ready(ad), ads.state.value)

        ads.remove()

        assertEquals(AdSlotState.Hidden, ads.state.value)
        assertTrue(ad.destroyed)
    }

    @Test
    fun theAdFollowsNoRuleAboutRowsUntilThereAreThree() {
        assertFalse(AdPlacement.fits(0))
        assertFalse(AdPlacement.fits(2))
        assertTrue(AdPlacement.fits(3))
        assertEquals(3, AdPlacement.AFTER_ROW)
    }

    @Suppress("unused")
    private val unused = Dispatchers.Unconfined
}
