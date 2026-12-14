package app.rocketjunkie.launchlist

import java.time.Duration
import java.time.Instant

/**
 * How old the data on screen is. The age is of the *data* (server time minus `dataAsOf` when it
 * was fetched), not of the fetch, plus the time elapsed since, measured on the monotonic clock so a
 * wrong phone clock does not matter.
 */
data class DataFreshness(
    /** Null before the backend's first poll: "Waiting for first update". */
    val dataAsOf: Instant?,
    /** The server's clock at the moment of the fetch. */
    val serverTime: Instant,
    /** `SystemClock.elapsedRealtime()` at the fetch. */
    val fetchedElapsedMillis: Long,
    /** The phone's wall clock at the fetch: only the fallback if the monotonic clock restarted (a reboot). */
    val fetchedWall: Instant,
) {
    fun age(elapsedNowMillis: Long, wallNow: Instant): Duration? {
        val asOf = dataAsOf ?: return null
        val sinceFetch = if (elapsedNowMillis >= fetchedElapsedMillis) {
            Duration.ofMillis(elapsedNowMillis - fetchedElapsedMillis)
        } else {
            // The device restarted since the fetch, so the monotonic clock started over.
            Duration.between(fetchedWall, wallNow)
        }
        val age = Duration.between(asOf, serverTime) + sinceFetch.coerceAtLeast(Duration.ZERO)
        return age.coerceAtLeast(Duration.ZERO)
    }

    fun isStale(elapsedNowMillis: Long, wallNow: Instant, staleAfter: Duration): Boolean {
        val age = age(elapsedNowMillis, wallNow) ?: return false
        return age > staleAfter
    }

    private fun Duration.coerceAtLeast(min: Duration) = if (this < min) min else this
}
