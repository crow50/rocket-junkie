package app.rocketjunkie.launchlist

import android.os.Looper
import app.rocketjunkie.alerts.FakeAlertScheduler
import app.rocketjunkie.alerts.InMemoryLaunchMemory
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.LaunchUpdate
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.LocalVisibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant

/** Seam: when the list refreshes by itself: when it becomes visible, then on its interval, only while visible. */
@RunWith(RobolectricTestRunner::class)
class LaunchListViewModelTest {
    private val source = FakeSource(fresh("launches-synthetic.json"))
    private val environment = LaunchListEnvironment(
        source = source,
        cache = MemoryCache(),
        settings = { LaunchListSettings(refreshEvery = Duration.ofMillis(200)) },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(),
    )

    /** Lets the main looper run for [millis] while the refreshes, which use another thread, finish. */
    private fun pump(millis: Long) {
        val end = System.nanoTime() + millis * 1_000_000
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(10)
        }
    }

    private fun fetches() = synchronized(source.etagsSent) { source.etagsSent.size }

    @Test
    fun refreshesAsSoonAsItIsVisibleAndThenOnTheInterval() {
        val vm = LaunchListViewModel(environment)
        vm.onVisible()
        pump(1_500)
        assertTrue("fetched ${fetches()} times", fetches() >= 3)
        vm.onHidden()
    }

    @Test
    fun stopsRefreshingWhenHidden() {
        val vm = LaunchListViewModel(environment)
        vm.onVisible()
        pump(600)
        vm.onHidden()
        pump(300) // anything already under way finishes
        val count = fetches()
        pump(1_000)
        assertEquals(count, fetches())
    }

    @Test
    fun becomingVisibleTwiceDoesNotStartTwoLoops() {
        val vm = LaunchListViewModel(environment.withInterval(Duration.ofMinutes(5)))
        vm.onVisible()
        vm.onVisible()
        pump(600)
        assertEquals(1, fetches())
        vm.onHidden()
    }

    @Test
    fun followsTheVisibleLaunchesOfAFreshListAndNoOthers() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val nearThePads = GeoPoint(28.4, -80.6)
        val vm = LaunchListViewModel(environment.withFollows(follows, home = MutableStateFlow(nearThePads)))
        vm.onVisible()
        pump(600)
        vm.onHidden()

        val followed = follows.followed.value
        // Known hour, upcoming, not overdue, near Home: Possible, since sky cover is not known yet.
        assertTrue(followed.containsAll(setOf("1", "2", "12", "16")))
        // Date TBD and Time TBD; tries that are over (success, failure, scrubbed); overdue ones.
        assertTrue(followed.intersect(setOf("3", "4", "5", "6", "7", "9", "10", "11", "17", "14", "15")).isEmpty())
    }

    @Test
    fun followsNothingWithoutAHome() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val vm = LaunchListViewModel(environment.withFollows(follows, home = MutableStateFlow(null)))
        vm.onVisible()
        pump(600)
        vm.onHidden()
        assertTrue(follows.followed.value.isEmpty())
    }

    @Test
    fun aLaunchTheUserUnfollowedIsNotFollowedByTheNextRefresh() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val vm = LaunchListViewModel(environment.withFollows(follows, home = MutableStateFlow(GeoPoint(28.4, -80.6))))
        vm.onVisible()
        pump(600)
        follows.unfollow("1")
        pump(600) // refreshes every 200 ms, so several more lists have come in
        vm.onHidden()
        assertFalse(follows.isFollowed("1"))
        assertTrue(follows.isFollowed("2"))
    }

    @Test
    fun settingAHomeFollowsTheVisibleLaunchesOfTheListAlreadyShown() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val home = MutableStateFlow<GeoPoint?>(null)
        // One refresh only, so no later list can be what triggers the follow.
        val vm = LaunchListViewModel(environment.withInterval(Duration.ofMinutes(5)).withFollows(follows, home))
        vm.onVisible()
        pump(600)

        home.value = GeoPoint(28.4, -80.6)
        pump(600)
        vm.onHidden()

        assertTrue(follows.isFollowed("1"))
    }

    /** What was heard by push since may be newer than the saved list, which must not undo it. */
    @Test
    fun aListOnlyReadFromTheSavedCopyDoesNotUndoWhatWasHeardSince() {
        val follows = FollowStore(InMemoryFollowPersistence()).also { it.follow("1") }
        val scheduler = FakeAlertScheduler()
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
        // A push moved Launch 1 to a time the saved list does not know.
        alerts.onPush(LaunchUpdate("1", "Hour precision, Go", "Go for Launch", Instant.parse("2030-01-01T12:00:00Z"), "Minute"))
        val heard = scheduler.pendingReminders("1")
        val cache = MemoryCache(CachedLaunches(fixture("launches-synthetic.json"), "\"v1\"", parsedFixture().let { DataFreshness(it.dataAsOf, it.serverTime, 0, NOW) }))
        val offline = LaunchListEnvironment(
            FakeSource(FetchResult.Unavailable(offline = true)), cache, { LaunchListSettings(refreshEvery = Duration.ofMillis(200)) },
            MutableClock(NOW), MutableElapsed(), follows, LocalVisibility(), alerts,
        )
        val vm = LaunchListViewModel(offline)
        vm.onVisible()
        pump(800)
        vm.onHidden()

        assertEquals(heard, scheduler.pendingReminders("1"))
        assertTrue(scheduler.posted.isEmpty())
    }

    @Test
    fun aLaunchFollowedWhileOfflineStillGetsItsRemindersFromTheSavedList() {
        val follows = FollowStore(InMemoryFollowPersistence()).also { it.follow("1") }
        val scheduler = FakeAlertScheduler()
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
        val cache = MemoryCache(CachedLaunches(fixture("launches-synthetic.json"), "\"v1\"", parsedFixture().let { DataFreshness(it.dataAsOf, it.serverTime, 0, NOW) }))
        val offline = LaunchListEnvironment(
            FakeSource(FetchResult.Unavailable(offline = true)), cache, { LaunchListSettings(refreshEvery = Duration.ofMillis(200)) },
            MutableClock(NOW), MutableElapsed(), follows, LocalVisibility(), alerts,
        )
        val vm = LaunchListViewModel(offline)
        vm.onVisible()
        pump(800)
        vm.onHidden()

        assertEquals(listOf(Duration.ofMinutes(10)), scheduler.pendingReminders("1").map { it.lead })
    }

    @Test
    fun aFollowedLaunchOfTheListGetsRemindersAndUnfollowingCancelsThem() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val scheduler = FakeAlertScheduler()
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
        // One refresh only, so it is the tap on the star that brings the change.
        val vm = LaunchListViewModel(
            environment.withInterval(Duration.ofMinutes(5)).withFollows(follows, MutableStateFlow(null), alerts),
        )
        vm.onVisible()
        pump(600)

        follows.follow("1")
        pump(600)
        assertEquals(listOf(Duration.ofMinutes(10)), scheduler.pendingReminders("1").map { it.lead })

        follows.unfollow("1")
        pump(600)
        vm.onHidden()
        assertTrue(scheduler.pendingReminders("1").isEmpty())
    }

    private fun LaunchListEnvironment.withFollows(
        follows: FollowStore,
        home: StateFlow<GeoPoint?>,
        alerts: LaunchAlerts? = null,
    ) = LaunchListEnvironment(source, cache, settings, wallClock, elapsedRealtime, follows, LocalVisibility(home = home), alerts)

    private fun LaunchListEnvironment.withInterval(interval: Duration) = LaunchListEnvironment(
        source, cache, { LaunchListSettings(refreshEvery = interval) }, wallClock, elapsedRealtime,
    )

    // #89: setting Home follows the Launches that may be visible from there, and the list says how many, with Undo.
    private val padNear = GeoPoint(28.56, -80.58)

    private fun homeEnvironment(home: MutableStateFlow<GeoPoint?>, follows: FollowStore) = LaunchListEnvironment(
        source = FakeSource(fresh("launches-synthetic.json")),
        cache = MemoryCache(),
        settings = { LaunchListSettings(refreshEvery = Duration.ofMillis(200)) },
        wallClock = MutableClock(NOW),
        elapsedRealtime = MutableElapsed(),
        follows = follows,
        visibility = LocalVisibility(home = home),
    )

    @Test
    fun settingHomeSaysWhatItFollowedAndUndoUnfollowsExactlyThoseForGood() {
        val home = MutableStateFlow<GeoPoint?>(null)
        val follows = FollowStore(InMemoryFollowPersistence())
        val vm = LaunchListViewModel(homeEnvironment(home, follows))
        vm.onVisible()
        pump(600)
        assertEquals(null, vm.autoFollowed.value)

        home.value = padNear
        pump(600)
        val told = vm.autoFollowed.value
        assertTrue("told of $told", told != null && told.isNotEmpty())
        assertEquals(told, follows.followed.value)

        vm.undoAutoFollow()
        assertEquals(null, vm.autoFollowed.value)
        assertEquals(emptySet<String>(), follows.followed.value)
        // The next list does not follow them again by itself: they were decided about.
        pump(800)
        assertEquals(emptySet<String>(), follows.followed.value)
        vm.onHidden()
    }

    @Test
    fun aHomeAlreadySetWhenTheAppStartsFollowsQuietlyAndSaysNothing() {
        val follows = FollowStore(InMemoryFollowPersistence())
        val vm = LaunchListViewModel(homeEnvironment(MutableStateFlow<GeoPoint?>(padNear), follows))
        vm.onVisible()
        pump(800)

        assertTrue(follows.followed.value.isNotEmpty())
        assertEquals(null, vm.autoFollowed.value)
        vm.onHidden()
    }

    @Test
    fun dismissingTheLineKeepsWhatWasFollowedAndRemovingHomeTakesTheLineAway() {
        val home = MutableStateFlow<GeoPoint?>(null)
        val follows = FollowStore(InMemoryFollowPersistence())
        val vm = LaunchListViewModel(homeEnvironment(home, follows))
        vm.onVisible()
        pump(600)
        home.value = padNear
        pump(600)
        val kept = follows.followed.value
        assertTrue(vm.autoFollowed.value != null)

        vm.dismissAutoFollowed()
        assertEquals(null, vm.autoFollowed.value)
        assertEquals(kept, follows.followed.value)

        home.value = null
        pump(300)
        assertEquals(kept, follows.followed.value)
        assertEquals(null, vm.autoFollowed.value)
        vm.onHidden()
    }

    // #55: the planned steps are fetched once for a Launch the tracker needs, not on every redraw.
    @Test
    fun theTrackersStepsAreFetchedOnceForALaunch() {
        var calls = 0
        val withTimelines = LaunchListEnvironment(
            source = FakeSource(fresh("launches-synthetic.json")),
            cache = MemoryCache(),
            settings = { LaunchListSettings(refreshEvery = Duration.ofMinutes(5)) },
            wallClock = MutableClock(NOW),
            elapsedRealtime = MutableElapsed(),
            timelines = TimelineSource { id ->
                calls++
                listOf(app.rocketjunkie.launchpage.TimelineStep(-60, "Terminal count $id", null))
            },
        )
        val vm = LaunchListViewModel(withTimelines)

        vm.needTimeline("13")
        pump(300)
        vm.needTimeline("13")
        vm.needTimeline("13")
        pump(300)

        assertEquals(1, calls)
        assertEquals("Terminal count 13", vm.timelines.value.getValue("13").single().name)
    }
}
