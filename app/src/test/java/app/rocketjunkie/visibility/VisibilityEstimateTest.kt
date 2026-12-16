package app.rocketjunkie.visibility

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: the Visibility estimate for a Launch, from Home, its Pad, its target time and sky cover.
 *
 * Expected values come from the rules agreed on issue #15. Distances are set with whole degrees of
 * latitude (1° ≈ 111.2 km), so 1° is about 111 km, 2° about 222 km and 3° about 334 km. Times are at
 * Cape Canaveral in December: 05:00Z is local midnight, 17:00Z near local noon.
 */
class VisibilityEstimateTest {
    private val home = GeoPoint(28.5, -80.6)
    private fun padDegreesNorth(degrees: Double) = GeoPoint(28.5 + degrees, -80.6)

    private val midnight = "2026-12-11T05:00:00Z"
    private val noon = "2026-12-11T17:00:00Z"
    private val dusk = "2026-12-11T23:00:00Z" // half an hour after sunset, sun about 6° down

    private data class Case(
        val name: String,
        val pad: GeoPoint,
        val at: String,
        val skyCoverPercent: Int?,
        val expected: Visibility?,
        val precision: String? = "Minute",
    )

    private val cases = listOf(
        Case("near, night, clear", padDegreesNorth(1.0), midnight, skyCoverPercent = 20, expected = Visibility.Likely),
        Case("near, night, sky cover unknown: Likely capped", padDegreesNorth(1.0), midnight, skyCoverPercent = null, expected = Visibility.Possible),
        Case("near, night, overcast", padDegreesNorth(1.0), midnight, skyCoverPercent = 80, expected = Visibility.Unlikely),
        Case("near, night, sky cover exactly at the limit", padDegreesNorth(1.0), midnight, skyCoverPercent = 50, expected = Visibility.Likely),
        Case("middle distance, night, clear", padDegreesNorth(2.0), midnight, skyCoverPercent = 20, expected = Visibility.Possible),
        Case("far, night, clear", padDegreesNorth(3.0), midnight, skyCoverPercent = 20, expected = Visibility.Unlikely),
        Case("near, twilight, clear", padDegreesNorth(1.0), dusk, skyCoverPercent = 20, expected = Visibility.Likely),
        Case("near, day, clear", padDegreesNorth(1.0), noon, skyCoverPercent = 20, expected = Visibility.Possible),
        Case("near, day, sky cover unknown", padDegreesNorth(1.0), noon, skyCoverPercent = null, expected = Visibility.Possible),
        Case("middle distance, day, clear", padDegreesNorth(2.0), noon, skyCoverPercent = 20, expected = Visibility.Unlikely),
        Case("precision to the second", padDegreesNorth(1.0), midnight, 20, Visibility.Likely, precision = "Second"),
        Case("precision to the hour", padDegreesNorth(1.0), midnight, 20, Visibility.Likely, precision = "Hour"),
        Case("Time TBD: day known, hour not", padDegreesNorth(1.0), midnight, 20, expected = null, precision = "Day"),
        Case("Date TBD: month only", padDegreesNorth(1.0), midnight, 20, expected = null, precision = "Month"),
        Case("precision value we have never seen", padDegreesNorth(1.0), midnight, 20, expected = null, precision = "Fortnight"),
        Case("precision missing", padDegreesNorth(1.0), midnight, 20, expected = null, precision = null),
    )

    @Test
    fun estimateFollowsTheAgreedThresholds() {
        for (case in cases) {
            val actual = estimateVisibility(
                home = home,
                pad = case.pad,
                targetTime = Instant.parse(case.at),
                targetTimePrecision = case.precision,
                skyCoverPercent = case.skyCoverPercent,
            )
            assertEquals(case.name, case.expected, actual?.visibility)
        }
    }

    @Test
    fun theEstimateSaysWhichInputsAndRuleProducedIt() {
        fun estimate(degrees: Double, at: String, skyCoverPercent: Int?) =
            estimateVisibility(home, padDegreesNorth(degrees), Instant.parse(at), "Minute", skyCoverPercent)!!

        val near = estimate(1.0, midnight, skyCoverPercent = null)
        assertEquals(111.2, near.distanceKm, 0.1)
        assertEquals(SunPosition.Night, near.sun)
        assertEquals(null, near.skyCoverPercent)
        assertEquals(VisibilityRule.NearDarkSkyUnknown, near.rule)

        assertEquals(VisibilityRule.NearDarkClear, estimate(1.0, dusk, skyCoverPercent = 20).rule)
        assertEquals(SunPosition.Twilight, estimate(1.0, dusk, skyCoverPercent = 20).sun)
        assertEquals(VisibilityRule.NearDaylight, estimate(1.0, noon, skyCoverPercent = 20).rule)
        assertEquals(VisibilityRule.FartherDark, estimate(2.0, midnight, skyCoverPercent = null).rule)
        assertEquals(VisibilityRule.FartherDaylight, estimate(2.0, noon, skyCoverPercent = null).rule)
        assertEquals(VisibilityRule.TooFar, estimate(3.0, midnight, skyCoverPercent = null).rule)
        assertEquals(VisibilityRule.Overcast, estimate(1.0, midnight, skyCoverPercent = 80).rule)
    }
}
