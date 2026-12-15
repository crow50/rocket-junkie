package app.rocketjunkie.launchpage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.NOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Seam: what is kept on the phone for each Launch opened. */
@RunWith(RobolectricTestRunner::class)
class LaunchDetailCacheTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun cache() = SharedPreferencesLaunchDetailCache(context, keep = 3)

    private fun cached(body: String, fetchedMinutesAgo: Long = 0, dataAsOf: Instant? = NOW) = CachedLaunches(
        body, "\"e\"",
        DataFreshness(dataAsOf, serverTime = NOW, fetchedElapsedMillis = 7, fetchedWall = NOW.minusSeconds(fetchedMinutesAgo * 60)),
    )

    @Test
    fun aSavedLaunchIsThereAfterARestart() {
        cache().save("1", cached("one"))
        cache().save("2", cached("two", dataAsOf = null))

        assertEquals(cached("one"), cache().load("1"))
        assertEquals(cached("two", dataAsOf = null), cache().load("2"))
        assertNull(cache().load("3"))
    }

    @Test
    fun aRemovedLaunchIsGone() {
        cache().save("1", cached("one"))
        cache().remove("1")

        assertNull(cache().load("1"))
    }

    @Test
    fun onlyTheMostRecentlyFetchedLaunchesAreKept() {
        cache().save("1", cached("one", fetchedMinutesAgo = 30))
        cache().save("2", cached("two", fetchedMinutesAgo = 20))
        cache().save("3", cached("three", fetchedMinutesAgo = 10))
        cache().save("4", cached("four"))

        assertEquals(listOf(null, "two", "three", "four"), listOf("1", "2", "3", "4").map { cache().load(it)?.body })
    }
}
