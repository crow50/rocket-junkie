package app.rocketjunkie.launchlist

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Seam: the last good response, kept on the device. */
@RunWith(RobolectricTestRunner::class)
class LaunchCacheTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val freshness = DataFreshness(
        dataAsOf = Instant.parse("2026-12-14T11:48:00Z"),
        serverTime = NOW,
        fetchedElapsedMillis = 42_000,
        fetchedWall = Instant.parse("2026-12-14T12:00:01Z"),
    )

    @Test
    fun startsEmpty() {
        assertNull(SharedPreferencesLaunchCache(context).load())
    }

    @Test
    fun survivesTheAppBeingClosed() {
        val cached = CachedLaunches(fixture("launches-synthetic.json"), "\"v1\"", freshness)
        SharedPreferencesLaunchCache(context).save(cached)
        // A new instance is what the app has after a restart.
        assertEquals(cached, SharedPreferencesLaunchCache(context).load())
    }

    @Test
    fun remembersThatTheBackendHadNotPolledYet() {
        val cached = CachedLaunches(fixture("launches-before-first-poll.json"), null, freshness.copy(dataAsOf = null))
        SharedPreferencesLaunchCache(context).save(cached)
        assertEquals(cached, SharedPreferencesLaunchCache(context).load())
    }

    @Test
    fun aNewerResponseReplacesTheOlderOne() {
        val cache = SharedPreferencesLaunchCache(context)
        cache.save(CachedLaunches("old", "\"1\"", freshness))
        cache.save(CachedLaunches(fixture("launches-empty.json"), null, freshness.copy(dataAsOf = null)))
        val loaded = cache.load()!!
        assertNull(loaded.etag)
        assertNull(loaded.freshness.dataAsOf)
    }
}
