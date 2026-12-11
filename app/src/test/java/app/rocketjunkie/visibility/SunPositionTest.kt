package app.rocketjunkie.visibility

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam: where the sun is, seen from a place at an instant.
 *
 * Expected elevations are worked from geometry, independent of the code: at local solar noon the
 * sun stands at 90° − |latitude − declination|, at local solar midnight at −(90° − |latitude +
 * declination|). Declination is about +23.44° at the June solstice, −23.44° at the December
 * solstice and 0° at the equinoxes. The tolerance covers the equation of time and the solar day
 * not starting exactly at the solstice.
 */
class SunPositionTest {
    private data class Case(val name: String, val place: GeoPoint, val at: String, val elevationDegrees: Double)

    private val elevationCases = listOf(
        Case("equator, June solstice noon at Greenwich", GeoPoint(0.0, 0.0), "2026-06-21T12:00:00Z", 66.56),
    )

    @Test
    fun sunElevationMatchesWorkedValues() {
        for (case in elevationCases) {
            assertEquals(case.name, case.elevationDegrees, sunElevationDegrees(case.place, Instant.parse(case.at)), 0.6)
        }
    }
}
