package app.rocketjunkie.launchlist

import app.rocketjunkie.events.EventPageController
import app.rocketjunkie.events.EventPageState
import app.rocketjunkie.launchpage.LaunchDetailCache
import app.rocketjunkie.launchpage.LaunchDetailSource
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: [CachedResource] conditional GET, 304 freshness rollover, 404 ETag clearing, and retry
 * recovery—including verifying that [EventPageController] shares the exact same rules (#216).
 */
@RunWith(RobolectricTestRunner::class)
class CachedResourceTest {
    private val eventBody =
        """{"dataAsOf":"2026-12-14T11:55:00.000Z","event":{"id":"1","name":"Crew-13 Relocation","type":{"id":"25","name":"Spacecraft Relocation"},"group":"always","date":"2026-12-14T15:00:00Z","datePrecision":"Minute","dateTbd":false,"timeTbd":false,"durationSeconds":3600,"location":"ISS","description":"Relocation","webcastLive":false,"lastUpdated":"2026-12-14T10:00:00Z","launchIds":[],"streams":[],"references":[],"provenance":{"class":"Asserted","agent":{"kind":"source","name":"Launch Library 2","version":null},"method":"events","retrievedAt":"2026-12-14T11:55:00Z","sourceUrl":null}}}"""

    private class MemDetailCache : LaunchDetailCache {
        val saved = mutableMapOf<String, CachedLaunches>()
        override fun load(id: String) = saved[id]
        override fun save(id: String, cached: CachedLaunches) {
            saved[id] = cached
        }
        override fun remove(id: String) {
            saved.remove(id)
        }
    }

    @Test
    fun eventPageControllerAdvancesAndPersistsFreshnessOn304() = runBlocking {
        val cache = MemDetailCache()
        val clock = MutableClock(NOW)
        val elapsed = MutableElapsed(5_000)
        val asked = mutableListOf<String?>()
        var answer: FetchResult = FetchResult.Fresh(eventBody, "\"e1\"", NOW)
        val source = LaunchDetailSource { _, etag ->
            asked += etag
            answer
        }
        val controller = EventPageController("1", source, cache, clock, elapsed)

        controller.refresh()
        val first = controller.state.value as EventPageState.Loaded
        assertEquals(Duration.ofMinutes(5), first.freshness.age(elapsed.millis, clock.now))

        // 10 minutes pass and the server answers 304 with its newer Date header.
        clock.now = NOW.plusSeconds(600)
        elapsed.millis += 600_000
        answer = FetchResult.NotModified(NOW.plusSeconds(600))
        controller.refresh()

        assertEquals(listOf(null, "\"e1\""), asked)
        val after304 = controller.state.value as EventPageState.Loaded
        assertEquals(Duration.ofMinutes(15), after304.freshness.age(elapsed.millis, clock.now))
        // Persisted freshness matches what is shown.
        assertEquals(NOW.plusSeconds(600), cache.load("event-1")?.freshness?.serverTime)
    }

    @Test
    fun eventPageControllerClearsEtagOn404AndRecoversAfterUnavailable() = runBlocking {
        val cache = MemDetailCache()
        val clock = MutableClock(NOW)
        val elapsed = MutableElapsed(5_000)
        val asked = mutableListOf<String?>()
        var answer: FetchResult = FetchResult.Unavailable(offline = true)
        val source = LaunchDetailSource { _, etag ->
            asked += etag
            answer
        }
        val controller = EventPageController("1", source, cache, clock, elapsed)

        controller.refresh()
        assertEquals(EventPageState.Unavailable(offline = true), controller.state.value)

        // Retry succeeds.
        answer = FetchResult.Fresh(eventBody, "\"e1\"", NOW)
        controller.refresh()
        assertTrue(controller.state.value is EventPageState.Loaded)

        // Server returns 404: cache and ETag are cleared.
        answer = FetchResult.NotFound
        controller.refresh()
        assertEquals(EventPageState.NotFound, controller.state.value)
        assertNull(cache.load("event-1"))

        // Next fetch must not send the cleared ETag.
        answer = FetchResult.Fresh(eventBody, "\"e2\"", NOW)
        controller.refresh()
        assertEquals(listOf(null, null, "\"e1\"", null), asked)
    }
}
