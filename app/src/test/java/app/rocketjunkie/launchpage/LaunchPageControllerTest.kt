package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

/** Seam: what one Launch page holds as it loads: caches, conditional GET, offline and 404. */
@RunWith(RobolectricTestRunner::class)
class LaunchPageControllerTest {
    private val elapsed = MutableElapsed(1_000)
    private val cache = MemoryDetailCache()
    private var listCache = listCache()
    private val source = FakeDetailSource("1" to detailFresh("launch-detail-normal.json"))

    private fun controller(id: String = "1") =
        LaunchPageController(id, source, cache, listCache, MutableClock(NOW), elapsed)

    private fun LaunchPageController.loaded() = state.value as LaunchPageState.Loaded

    @Test
    fun theListsDataShowsFirstAndTheDetailThenReplacesIt() = runBlocking {
        val page = controller()

        page.restore()
        assertEquals("Hour precision, Go", page.loaded().detail.launch.name)
        // The mission summary comes from the detail only.
        assertNull(page.loaded().detail.missionDescription)
        assertEquals(Instant.parse("2026-12-14T11:48:00Z"), page.loaded().freshness.dataAsOf)
        assertEquals(emptyList<Pair<String, String?>>(), source.asked)

        page.refresh()
        assertEquals("A synthetic batch of test satellites.", page.loaded().detail.missionDescription)
        assertEquals(Instant.parse("2026-12-14T11:55:00Z"), page.loaded().freshness.dataAsOf)
    }

    /** Opens the page once online, so the phone has saved it. */
    private suspend fun openOnce(id: String = "1") {
        controller(id).refresh()
        source.asked.clear()
    }

    @Test
    fun aLaunchOpenedBeforeReopensOfflineWithTheBannerAndItsDataAge() = runBlocking {
        openOnce()
        source.offline = true
        listCache = MemoryCache() // it has left the list
        val page = controller()

        page.refresh()

        assertEquals("A synthetic batch of test satellites.", page.loaded().detail.missionDescription)
        assertEquals(true, page.loaded().offline)
        assertEquals(Instant.parse("2026-12-14T11:55:00Z"), page.loaded().freshness.dataAsOf)
    }

    @Test
    fun reopeningSendsTheSavedETagAndA304KeepsTheSavedPage() = runBlocking {
        openOnce()
        source.answers["1"] = FetchResult.NotModified(NOW.plusSeconds(600))
        elapsed.millis += 600_000
        val page = controller()

        page.refresh()

        assertEquals(listOf<Pair<String, String?>>("1" to "\"d1\""), source.asked)
        assertEquals("A synthetic batch of test satellites.", page.loaded().detail.missionDescription)
        assertEquals(false, page.loaded().offline)
        // The server's clock moved on ten minutes, so the same data is now 15 minutes old.
        assertEquals(Duration.ofMinutes(15), page.loaded().freshness.age(elapsed.millis, NOW))
    }

    @Test
    fun aNeverOpenedLaunchOfflineIsUnavailable() = runBlocking {
        source.offline = true
        listCache = MemoryCache()
        val page = controller()

        page.refresh()

        assertEquals(LaunchPageState.Unavailable(offline = true), page.state.value)
    }

    @Test
    fun aLaunchOnlySeenInTheListKeepsItsListDataOffline() = runBlocking {
        source.offline = true
        val page = controller()

        page.refresh()

        assertEquals("Hour precision, Go", page.loaded().detail.launch.name)
        assertEquals(true, page.loaded().offline)
        assertEquals(true, page.loaded().refreshFailed)
    }

    @Test
    fun anUnknownIdIsNotFound() = runBlocking {
        val page = controller("999")

        page.refresh()

        assertEquals(LaunchPageState.NotFound, page.state.value)
    }

    @Test
    fun a404ForgetsTheSavedCopy() = runBlocking {
        openOnce()
        source.answers.remove("1")
        val page = controller()

        page.refresh()

        assertEquals(LaunchPageState.NotFound, page.state.value)
        assertNull(cache.load("1"))
    }

    @Test
    fun anUnreadableAnswerKeepsWhatIsShownAndSaysTheRefreshFailed() = runBlocking {
        openOnce()
        source.answers["1"] = FetchResult.Fresh("<html>", "\"x\"", NOW)
        val page = controller()

        page.refresh()

        assertEquals("A synthetic batch of test satellites.", page.loaded().detail.missionDescription)
        assertEquals(true, page.loaded().refreshFailed)
        assertEquals(false, page.loaded().offline)
        assertEquals("\"d1\"", cache.load("1")?.etag)
    }

    private fun chain() {
        source.answers["11"] = detailFresh("launch-detail-scrubbed.json", "\"d11\"")
        source.answers["12"] = detailFresh("launch-detail-retry.json", "\"d12\"")
    }

    @Test
    fun aScrubbedTryAlsoHoldsItsNextTry() = runBlocking {
        chain()
        val page = controller("11")

        page.refresh()

        assertEquals(Instant.parse("2026-12-16T02:00:00Z"), page.loaded().next?.launch?.targetTime)
        assertNull(page.loaded().previous)
    }

    @Test
    fun aRetryAlsoHoldsTheScrubbedTryBeforeItOnlineAndAfterwardsOffline() = runBlocking {
        chain()
        controller("12").refresh()
        source.offline = true
        listCache = MemoryCache()

        val page = controller("12")
        page.refresh()

        assertEquals("11", page.loaded().previous?.launch?.id)
        assertEquals("scrub-inference", page.loaded().previous?.scrub?.provenance?.agentName)
        assertNull(page.loaded().next)
    }
}
