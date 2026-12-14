package app.rocketjunkie.launchlist

import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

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

    private fun LaunchListEnvironment.withInterval(interval: Duration) = LaunchListEnvironment(
        source, cache, { LaunchListSettings(refreshEvery = interval) }, wallClock, elapsedRealtime,
    )
}
