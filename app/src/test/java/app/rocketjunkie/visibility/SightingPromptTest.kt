package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.parsedFixture
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: which Launch, if any, the list asks "Did you see it?" about. The fixture's Launches all lift off
 * from Cape Canaveral. "9" (success, 06:00Z, dark) and "10" (failure, 20:00Z the day before, daylight)
 * have flown; "11" is a scrubbed try.
 */
@RunWith(RobolectricTestRunner::class)
class SightingPromptTest {
    private val nearThePad = GeoPoint(28.4, -80.6)
    private val farFromThePad = GeoPoint(40.7, -74.0) // New York, about 1,500 km away
    private val launches = parsedFixture().launches
    private val askAfter = Duration.ofMinutes(30)
    private val recentFor = Duration.ofHours(24)

    private fun ask(
        followed: Set<String> = setOf("9", "10"),
        home: GeoPoint? = nearThePad,
        sightings: List<Sighting> = emptyList(),
        now: Instant = NOW,
        from: List<ApiLaunch> = launches,
    ): String? = launchToAskAbout(from, followed, home, sightings, now, askAfter, recentFor, VisibilityConfig.Default)?.id

    @Test
    fun asksAboutAFollowedLaunchThatHasFlownAndWasLikelyOrPossibleToBeSeen() {
        assertEquals("9", ask(followed = setOf("9")))
    }

    @Test
    fun asksAboutTheMostRecentOfSeveral() {
        assertEquals("9", ask(followed = setOf("9", "10")))
    }

    @Test
    fun waitsUntilTheTargetTimePlusTheDelay() {
        val target = launches.first { it.id == "9" }.targetTime!!

        assertNull(ask(followed = setOf("9"), now = target.plus(Duration.ofMinutes(29))))
        assertEquals("9", ask(followed = setOf("9"), now = target.plus(Duration.ofMinutes(30))))
    }

    /** The list drops a flown Launch after its recent period, so the question goes with it. */
    @Test
    fun stopsAskingOnceTheLaunchIsNoLongerRecent() {
        val target = launches.first { it.id == "9" }.targetTime!!

        assertEquals("9", ask(followed = setOf("9"), now = target.plus(Duration.ofHours(23))))
        assertNull(ask(followed = setOf("9"), now = target.plus(Duration.ofHours(25))))
        // 17 flew on the 10th, and is followed.
        assertNull(ask(followed = setOf("17")))
    }

    @Test
    fun neverAsksAboutALaunchTheUserDoesNotFollow() {
        assertNull(ask(followed = setOf("1", "12")))
    }

    @Test
    fun asksOnlyOncePerLaunchWhateverTheAnswer() {
        for (answer in SightingAnswer.entries) {
            assertEquals("10", ask(sightings = listOf(Sighting("9", answer))))
            assertNull(ask(sightings = listOf(Sighting("9", answer), Sighting("10", answer))))
        }
    }

    @Test
    fun neverAsksAboutALaunchTooFarToHaveBeenWorthLookingFor() {
        assertNull(ask(home = farFromThePad))
    }

    @Test
    fun neverAsksWithoutAHome() {
        assertNull(ask(home = null))
    }

    @Test
    fun neverAsksAboutATryThatDidNotHappenOrHasNotYet() {
        // 11 was scrubbed; 1 and 8 have not flown or are in flight.
        assertNull(ask(followed = setOf("11", "1", "8", "13")))
    }

    @Test
    fun neverAsksAboutDateTbdOrTimeTbd() {
        val flownButUndated = launches.first { it.id == "9" }.let {
            listOf(it.copy(timeTbd = true), it.copy(id = "9b", dateTbd = true))
        }

        assertNull(ask(followed = setOf("9", "9b"), from = flownButUndated))
    }

    @Test
    fun judgesLikelyOrPossibleByTheTunedDistances() {
        // 1,500 km away is far outside range, however far the distances have been widened (at most 30%).
        val widest = VisibilityTuning.config(List(50) { Sighting("x$it", SightingAnswer.Saw) })

        assertNull(launchToAskAbout(launches, setOf("9"), farFromThePad, emptyList(), NOW, askAfter, recentFor, widest))
    }
}
