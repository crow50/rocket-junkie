package app.rocketjunkie.launchlist

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

/** Seam: the list's states, as the screen sees them, with fixtures standing in for the backend. */
@RunWith(RobolectricTestRunner::class)
class LaunchListControllerTest {
    private val wall = MutableClock(NOW)
    private val elapsed = MutableElapsed(1_000)
    private val cache = MemoryCache()

    private fun controller(source: LaunchSource, cache: LaunchCache = this.cache) =
        LaunchListController(source, cache, wall, elapsed)

    private fun loaded(c: LaunchListController) = c.state.value as LaunchListState.Loaded
    private fun age(c: LaunchListController) = loaded(c).freshness.age(elapsed(), wall.instant())

    @Test
    fun startsLoadingWithNothingSaved() {
        assertEquals(LaunchListState.Loading, controller(FakeSource(fresh("launches-synthetic.json"))).state.value)
    }

    @Test
    fun showsTheListAndItsAgeOnceFetched() = runBlocking {
        val c = controller(FakeSource(fresh("launches-synthetic.json")))
        c.refresh()
        assertEquals(17, loaded(c).launches.size)
        assertEquals(Duration.ofMinutes(12), age(c))
        assertFalse(loaded(c).offline)
        assertFalse(loaded(c).refreshFailed)
    }

    @Test
    fun theAgeComesFromTheServersClockNotThePhones() = runBlocking {
        // The phone's clock is three days behind; the server's Date header says it is 12:00.
        wall.now = NOW.minus(Duration.ofDays(3))
        val c = controller(FakeSource(fresh("launches-synthetic.json", serverTime = NOW)))
        c.refresh()
        assertEquals(Duration.ofMinutes(12), age(c))
        elapsed.millis += 4 * 60_000
        wall.now = wall.now.plus(Duration.ofHours(9)) // the phone's clock jumps; elapsed time does not
        assertEquals(Duration.ofMinutes(16), age(c))
    }

    @Test
    fun theBodysServerTimeBeatsTheHeader() = runBlocking {
        val c = controller(FakeSource(fresh("launches-with-server-time.json", serverTime = Instant.parse("2030-01-01T00:00:00Z"))))
        c.refresh()
        assertEquals(Duration.ofMinutes(12), age(c))
    }

    @Test
    fun beforeTheFirstPollItIsWaitingNotAnErrorAndHasNoAge() = runBlocking {
        val c = controller(FakeSource(fresh("launches-before-first-poll.json")))
        c.refresh()
        val state = loaded(c)
        assertNull(state.freshness.dataAsOf)
        assertTrue(state.launches.isEmpty())
        assertNull(age(c))
    }

    @Test
    fun anEmptyListAfterAPollIsEmptyNotWaiting() = runBlocking {
        val c = controller(FakeSource(fresh("launches-empty.json")))
        c.refresh()
        assertTrue(loaded(c).launches.isEmpty())
        assertNotNull(loaded(c).freshness.dataAsOf)
    }

    @Test
    fun noCacheAndNoConnectionIsTheOfflineState() = runBlocking {
        val c = controller(FakeSource(FetchResult.Unavailable(offline = true)))
        c.refresh()
        assertEquals(LaunchListState.Failed(offline = true), c.state.value)
    }

    @Test
    fun noCacheAndAServerErrorIsTheErrorState() = runBlocking {
        val c = controller(FakeSource(FetchResult.Unavailable(offline = false)))
        c.refresh()
        assertEquals(LaunchListState.Failed(offline = false), c.state.value)
    }

    @Test
    fun anUnreadableAnswerIsAnErrorAndIsNotCached() = runBlocking {
        val c = controller(FakeSource(FetchResult.Fresh("<html>Bad gateway</html>", null, NOW)))
        c.refresh()
        assertEquals(LaunchListState.Failed(offline = false), c.state.value)
        assertNull(cache.saved)
    }

    @Test
    fun retryAfterAFailureLoadsTheList() = runBlocking {
        val c = controller(FakeSource(FetchResult.Unavailable(offline = true), fresh("launches-synthetic.json")))
        c.refresh()
        c.refresh()
        assertEquals(17, loaded(c).launches.size)
    }

    @Test
    fun theListSurvivesTheAppBeingRestarted() = runBlocking {
        controller(FakeSource(fresh("launches-synthetic.json"))).refresh()
        // A new controller over the same saved cache is what a restart looks like. It is offline.
        elapsed.millis += 2 * 60_000
        val restarted = controller(FakeSource(FetchResult.Unavailable(offline = true)))
        assertEquals(LaunchListState.Loading, restarted.state.value) // nothing read on the main thread
        restarted.restore()
        assertEquals(17, loaded(restarted).launches.size)
        assertEquals(Duration.ofMinutes(14), age(restarted))
    }

    @Test
    fun offlineWithACacheKeepsTheListAndSaysSo() = runBlocking {
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Unavailable(offline = true)))
        c.refresh()
        val before = loaded(c).launches
        elapsed.millis += 5 * 60_000
        c.refresh()
        val after = loaded(c)
        assertSame(before, after.launches)
        assertTrue(after.offline)
        assertTrue(after.refreshFailed)
        assertEquals("the data keeps ageing", Duration.ofMinutes(17), age(c))
    }

    @Test
    fun aFailedRefreshKeepsTheListAndAddsCouldntRefreshButNotOffline() = runBlocking {
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Unavailable(offline = false)))
        c.refresh()
        c.refresh()
        val state = loaded(c)
        assertEquals(17, state.launches.size)
        assertFalse(state.offline)
        assertTrue(state.refreshFailed)
    }

    @Test
    fun aFailedRefreshDoesNotOverwriteTheCache() = runBlocking {
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Unavailable(offline = true)))
        c.refresh()
        val saved = cache.saved
        c.refresh()
        assertSame(saved, cache.saved)
    }

    @Test
    fun theNextSuccessClearsTheOfflineFlags() = runBlocking {
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Unavailable(offline = true), fresh("launches-synthetic.json")))
        repeat(3) { c.refresh() }
        assertFalse(loaded(c).offline)
        assertFalse(loaded(c).refreshFailed)
    }

    @Test
    fun aRefreshSendsTheEtagItHolds() = runBlocking {
        val source = FakeSource(fresh("launches-synthetic.json", etag = "\"v1\""), FetchResult.NotModified(NOW))
        val c = controller(source)
        c.refresh()
        c.refresh()
        assertEquals(listOf(null, "\"v1\""), source.etagsSent)
    }

    @Test
    fun aRestartedAppSendsTheSavedEtag() = runBlocking {
        controller(FakeSource(fresh("launches-synthetic.json", etag = "\"v1\""))).refresh()
        val source = FakeSource(FetchResult.NotModified(NOW))
        controller(source).refresh()
        assertEquals(listOf<String?>("\"v1\""), source.etagsSent)
    }

    @Test
    fun a304UpdatesTheDataAgeWithoutRedrawingTheList() = runBlocking {
        val source = FakeSource(fresh("launches-synthetic.json"), FetchResult.NotModified(NOW.plus(Duration.ofMinutes(10))))
        val c = controller(source)
        c.refresh()
        val before = loaded(c)
        elapsed.millis += 10 * 60_000
        wall.now = NOW.plus(Duration.ofMinutes(10))
        c.refresh()
        val after = loaded(c)
        assertSame("the same list instance, so nothing is redrawn", before.launches, after.launches)
        // Server time moved 10 minutes, so the age is 12 + 10 and counts from the new fetch.
        assertEquals(Duration.ofMinutes(22), after.freshness.age(elapsed(), wall.instant()))
        assertEquals(NOW.plus(Duration.ofMinutes(10)), after.freshness.serverTime)
    }

    @Test
    fun a304IsSavedSoARestartKnowsTheNewAge() = runBlocking {
        val source = FakeSource(fresh("launches-synthetic.json"), FetchResult.NotModified(NOW.plus(Duration.ofMinutes(10))))
        val c = controller(source)
        c.refresh()
        elapsed.millis += 10 * 60_000
        wall.now = NOW.plus(Duration.ofMinutes(10))
        c.refresh()
        val restarted = controller(FakeSource(FetchResult.Unavailable(offline = true)))
        restarted.restore()
        assertEquals(Duration.ofMinutes(22), age(restarted))
    }

    @Test
    fun a200ThatChangedNothingInTheListDoesNotRedrawIt() = runBlocking {
        // Same Launches, newer dataAsOf: the ETag changes today because it covers dataAsOf.
        val newer = fixture("launches-synthetic.json").replace("11:48:00", "11:55:00")
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Fresh(newer, "\"v2\"", NOW)))
        c.refresh()
        val before = loaded(c)
        c.refresh()
        assertSame(before.launches, loaded(c).launches)
        assertEquals(Duration.ofMinutes(5), age(c))
    }

    @Test
    fun a200WithAChangedLaunchReplacesTheList() = runBlocking {
        val changed = fixture("launches-synthetic.json").replace("Hour precision, Go", "Hour precision, Renamed")
        val c = controller(FakeSource(fresh("launches-synthetic.json"), FetchResult.Fresh(changed, "\"v2\"", NOW)))
        c.refresh()
        c.refresh()
        assertTrue(loaded(c).launches.any { it.name == "Hour precision, Renamed" })
    }

    @Test
    fun refreshingIsReportedWhileItRuns() = runBlocking {
        val seen = mutableListOf<Boolean>()
        lateinit var c: LaunchListController
        c = controller(LaunchSource {
            seen += c.refreshing.value
            fresh("launches-empty.json")
        })
        c.refresh()
        assertEquals(listOf(true), seen)
        assertFalse(c.refreshing.value)
    }

    @Test
    fun aRefreshShowsTheSavedListFirstEvenWithoutRestore() = runBlocking {
        controller(FakeSource(fresh("launches-synthetic.json"))).refresh()
        val restarted = controller(FakeSource(FetchResult.Unavailable(offline = true)))
        restarted.refresh()
        assertEquals(17, loaded(restarted).launches.size)
        assertTrue(loaded(restarted).offline)
    }

    /** A list read from the saved copy may be older than what the phone has since heard by push. */
    @Test
    fun aSavedListIsNotConfirmedUntilTheServerAnswers() = runBlocking {
        controller(FakeSource(fresh("launches-synthetic.json"))).refresh()

        val offline = controller(FakeSource(FetchResult.Unavailable(offline = true)))
        offline.restore()
        assertFalse(loaded(offline).confirmed)
        offline.refresh()
        assertFalse(loaded(offline).confirmed)

        val online = controller(FakeSource(fresh("launches-synthetic.json")))
        online.restore()
        assertFalse(loaded(online).confirmed)
        online.refresh()
        assertTrue(loaded(online).confirmed)
    }

    @Test
    fun aListTheServerSaysIsUnchangedIsConfirmed() = runBlocking {
        controller(FakeSource(fresh("launches-synthetic.json"))).refresh()

        val again = controller(FakeSource(FetchResult.NotModified(NOW)))
        again.restore()
        again.refresh()

        assertTrue(loaded(again).confirmed)
    }
}
