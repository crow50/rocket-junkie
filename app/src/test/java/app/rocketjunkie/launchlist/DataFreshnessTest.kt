package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Seam: how old the data is, from the server's clock and the phone's monotonic one. */
class DataFreshnessTest {
    private val dataAsOf = Instant.parse("2026-12-14T11:48:00Z")
    private val serverTime = Instant.parse("2026-12-14T12:00:00Z")

    private fun freshness(wallAtFetch: Instant = serverTime, elapsedAtFetch: Long = 5_000) =
        DataFreshness(dataAsOf, serverTime, elapsedAtFetch, wallAtFetch)

    @Test
    fun ageIsServerTimeMinusDataAsOfAtFetch() {
        assertEquals(Duration.ofMinutes(12), freshness().age(elapsedNowMillis = 5_000, wallNow = serverTime))
    }

    @Test
    fun ageGrowsWithTheTimeElapsedSinceTheFetch() {
        val age = freshness().age(elapsedNowMillis = 5_000 + 3 * 60_000, wallNow = serverTime)
        assertEquals(Duration.ofMinutes(15), age)
    }

    @Test
    fun aWrongPhoneClockDoesNotChangeTheAge() {
        // The phone thinks it is three days ago. The age must come from the server's clock.
        val wrongWall = serverTime.minus(Duration.ofDays(3))
        val f = freshness(wallAtFetch = wrongWall)
        assertEquals(Duration.ofMinutes(12), f.age(5_000, wrongWall))
        assertEquals(Duration.ofMinutes(14), f.age(5_000 + 2 * 60_000, wrongWall.plusSeconds(10 * 3600)))
    }

    @Test
    fun staleOnlyAboveTheThreshold() {
        val threshold = Duration.ofMinutes(30)
        val f = DataFreshness(dataAsOf, serverTime, 0, serverTime)
        // Age at fetch is 12 minutes.
        assertFalse(f.isStale(17 * 60_000, serverTime, threshold)) // 29 minutes
        assertFalse(f.isStale(18 * 60_000, serverTime, threshold)) // exactly 30
        assertTrue(f.isStale(18 * 60_000 + 1_000, serverTime, threshold)) // 30 minutes 1 second
    }

    @Test
    fun withoutDataAsOfThereIsNoAgeAndNothingIsStale() {
        val f = DataFreshness(null, serverTime, 0, serverTime)
        assertNull(f.age(10 * 60_000, serverTime))
        assertFalse(f.isStale(10_000 * 60_000, serverTime, Duration.ofMinutes(30)))
    }

    @Test
    fun afterARebootTheMonotonicClockStartedOverSoTheWallClockStandsIn() {
        val f = freshness(wallAtFetch = serverTime, elapsedAtFetch = 900_000)
        val age = f.age(elapsedNowMillis = 10_000, wallNow = serverTime.plus(Duration.ofMinutes(5)))
        assertEquals(Duration.ofMinutes(17), age)
    }

    @Test
    fun theAgeIsNeverNegative() {
        val f = DataFreshness(serverTime.plusSeconds(60), serverTime, 0, serverTime)
        assertEquals(Duration.ZERO, f.age(0, serverTime))
    }
}
