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

    private val longyearbyen = GeoPoint(78.22, 15.65)
    private val southPole = GeoPoint(-90.0, 0.0)

    private val elevationCases = listOf(
        Case("equator, June solstice noon at Greenwich", GeoPoint(0.0, 0.0), "2026-06-21T12:00:00Z", 66.56),
        Case("Longyearbyen, midnight sun at June solstice", longyearbyen, "2026-06-21T22:57:00Z", 11.66),
        Case("Longyearbyen, polar night noon at December solstice", longyearbyen, "2026-12-21T10:57:00Z", -11.66),
        Case("South Pole, June solstice", southPole, "2026-06-21T12:00:00Z", -23.44),
        Case("South Pole, December solstice", southPole, "2026-12-21T00:00:00Z", 23.44),
    )

    @Test
    fun sunElevationMatchesWorkedValues() {
        for (case in elevationCases) {
            assertEquals(case.name, case.elevationDegrees, sunElevationDegrees(case.place, Instant.parse(case.at)), 0.6)
        }
    }

    private data class PositionCase(val name: String, val place: GeoPoint, val at: String, val expected: SunPosition)

    private val positionCases = listOf(
        PositionCase("midnight sun counts as day", longyearbyen, "2026-06-21T22:57:00Z", SunPosition.Day),
        PositionCase("polar night noon is twilight, not day", longyearbyen, "2026-12-21T10:57:00Z", SunPosition.Twilight),
        PositionCase("South Pole in June is night all day", southPole, "2026-06-21T12:00:00Z", SunPosition.Night),
        PositionCase("South Pole in December is day all day", southPole, "2026-12-21T00:00:00Z", SunPosition.Day),
        PositionCase("just east of the date line at its noon", GeoPoint(0.0, 179.9), "2026-03-20T00:00:00Z", SunPosition.Day),
        PositionCase("just west of the date line at the same instant", GeoPoint(0.0, -179.9), "2026-03-20T00:00:00Z", SunPosition.Day),
        PositionCase("Greenwich at that instant is midnight", GeoPoint(0.0, 0.0), "2026-03-20T00:00:00Z", SunPosition.Night),
        // Sun about 3° below the horizon: civil twilight, when a launch plume is lit against a dark sky.
        PositionCase("equator 12 minutes after sunset", GeoPoint(0.0, 0.0), "2026-03-20T18:19:00Z", SunPosition.Twilight),
    )

    @Test
    fun sunPositionIsDayTwilightOrNight() {
        for (case in positionCases) {
            assertEquals(case.name, case.expected, sunPositionAt(case.place, Instant.parse(case.at)))
        }
    }
}
