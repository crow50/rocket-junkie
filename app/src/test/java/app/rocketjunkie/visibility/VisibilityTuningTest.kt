package app.rocketjunkie.visibility

import app.rocketjunkie.visibility.SightingAnswer.DidNot
import app.rocketjunkie.visibility.SightingAnswer.Saw
import app.rocketjunkie.visibility.SightingAnswer.Skipped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seam: how a list of "Did you see it?" answers moves the Visibility distances. Starting values are
 * 150 km and 250 km (VisibilityConfig); a step is 5% of them and the limit is 30%, from issue #20.
 */
class VisibilityTuningTest {
    private fun answers(vararg answer: SightingAnswer) = answer.mapIndexed { i, a -> Sighting("launch-$i", a) }

    private fun tuned(vararg answer: SightingAnswer) = VisibilityTuning.config(answers(*answer))

    @Test
    fun noAnswersLeaveTheStartingThresholds() {
        assertEquals(VisibilityConfig.Default, tuned())
        assertEquals(0, tuned().tunedPercent)
    }

    @Test
    fun sawItWidensBothDistancesByFivePercentOfTheirStart() {
        val config = tuned(Saw)

        assertEquals(157.5, config.likelyWithinKm, 1e-9)
        assertEquals(262.5, config.possibleWithinKm, 1e-9)
        assertEquals(5, config.tunedPercent)
    }

    @Test
    fun didNotNarrowsBothDistancesByFivePercentOfTheirStart() {
        val config = tuned(DidNot)

        assertEquals(142.5, config.likelyWithinKm, 1e-9)
        assertEquals(237.5, config.possibleWithinKm, 1e-9)
        assertEquals(-5, config.tunedPercent)
    }

    private fun tunedWithReasons(vararg reason: SightingReason?) =
        VisibilityTuning.config(reason.mapIndexed { i, r -> Sighting("launch-$i", DidNot, r) })

    @Test
    fun didNotBecauseItWasTooFarNarrowsButCloudsAndNotLookingChangeNothing() {
        assertEquals(-5, tunedWithReasons(SightingReason.TooFar).tunedPercent)
        assertEquals(VisibilityConfig.Default, tunedWithReasons(SightingReason.Clouds, SightingReason.NotLooking))
        // An answer saved before the reason was asked still narrows.
        assertEquals(-5, tunedWithReasons(null).tunedPercent)
    }

    @Test
    fun skippingChangesNothing() {
        assertEquals(VisibilityConfig.Default, tuned(Skipped, Skipped))
    }

    @Test
    fun opposingAnswersCancel() {
        assertEquals(VisibilityConfig.Default, tuned(Saw, DidNot))
    }

    @Test
    fun noNumberOfSawItAnswersGoesPastThirtyPercentAbove() {
        val config = tuned(*Array(50) { Saw })

        assertEquals(195.0, config.likelyWithinKm, 1e-9)
        assertEquals(325.0, config.possibleWithinKm, 1e-9)
        assertEquals(30, config.tunedPercent)
    }

    @Test
    fun noNumberOfDidNotAnswersGoesPastThirtyPercentBelow() {
        val config = tuned(*Array(50) { DidNot })

        assertEquals(105.0, config.likelyWithinKm, 1e-9)
        assertEquals(175.0, config.possibleWithinKm, 1e-9)
        assertEquals(-30, config.tunedPercent)
    }

    /** At the limit, the next answer the other way moves off it: the bound is a wall, not a tally. */
    @Test
    fun anAnswerTheOtherWayMovesOffTheLimit() {
        assertEquals(20, tuned(*Array(10) { Saw }, DidNot, DidNot).tunedPercent)
    }

    @Test
    fun everythingElseStaysAsItStarted() {
        val config = tuned(Saw, Saw, Saw)

        assertEquals(VisibilityConfig.Default.maxSkyCoverPercent, config.maxSkyCoverPercent)
        assertEquals(VisibilityConfig.Default.dayAboveSunElevationDegrees, config.dayAboveSunElevationDegrees, 0.0)
        assertEquals(VisibilityConfig.Default.nightBelowSunElevationDegrees, config.nightBelowSunElevationDegrees, 0.0)
    }

    @Test
    fun theWiderRangeNeverFallsBelowTheNearerOne() {
        for (n in -10..10) {
            val answers = if (n >= 0) Array(n) { Saw } else Array(-n) { DidNot }
            val config = tuned(*answers)
            assertTrue("after $n", config.possibleWithinKm >= config.likelyWithinKm)
        }
    }
}
