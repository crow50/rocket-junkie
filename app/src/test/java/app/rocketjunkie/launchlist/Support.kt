package app.rocketjunkie.launchlist

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The clock every fixture is written against. */
val NOW: Instant = Instant.parse("2026-12-14T12:00:00Z")

fun fixture(name: String): String =
    checkNotNull(object {}.javaClass.classLoader?.getResource("fixtures/$name")) { "No fixture $name" }.readText()

/** A phone clock a test can move, or set wrong. */
class MutableClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
}

/** A monotonic clock a test can move. */
class MutableElapsed(var millis: Long = 1_000) : () -> Long {
    override fun invoke(): Long = millis
}

class MemoryCache(var saved: CachedLaunches? = null) : LaunchCache {
    override fun load() = saved
    override fun save(cached: CachedLaunches) {
        saved = cached
    }
}

/** Answers with [results] in order (the last one repeats) and records the ETag each request sent. */
class FakeSource(vararg results: FetchResult) : LaunchSource {
    val results = ArrayDeque(results.toList())
    val etagsSent = mutableListOf<String?>()
    override fun fetch(etag: String?): FetchResult {
        etagsSent += etag
        return if (results.size > 1) results.removeFirst() else results.first()
    }
}

fun fresh(fixture: String, etag: String? = "\"v1\"", serverTime: Instant? = NOW) =
    FetchResult.Fresh(fixture(fixture), etag, serverTime)

/** Parses the main fixture as the phone would at [NOW]. */
fun parsedFixture(name: String = "launches-synthetic.json", at: Instant = NOW) = LaunchListJson.parse(fixture(name), at)
