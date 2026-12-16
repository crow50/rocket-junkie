package app.rocketjunkie.launchpage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Seam: how a rocket's numbers read in the phone's units (issue #60). Expected strings are worked by hand. */
class RocketFormatTest {
    private val metric = RocketFormat(Locale.UK)
    private val imperial = RocketFormat(Locale.US)

    @Test
    fun unitsFollowTheLocale() {
        assertEquals(Units.IMPERIAL, Units.of(Locale.US))
        assertEquals(Units.IMPERIAL, Units.of(Locale("en", "LR")))
        assertEquals(Units.METRIC, Units.of(Locale.UK))
        assertEquals(Units.METRIC, Units.of(Locale.GERMANY))
        assertEquals(Units.METRIC, Units.of(Locale.ROOT))
    }

    @Test
    fun metricValuesAreShownAsGiven() {
        assertEquals("70 m", metric.length(70.0))
        assertEquals("3.65 m", metric.length(3.65))
        assertEquals("549 t", metric.mass(549.0))
        assertEquals("22,800 kg", metric.payload(22800.0))
        assertEquals("7,607 kN", metric.thrust(7607.0))
        assertEquals("574 km", metric.distance(574.0))
    }

    @Test
    fun imperialValuesAreConvertedAndRoundedToThreeFiguresSoTheyClaimNoMorePrecisionThanTheyHad() {
        assertEquals("230 ft", imperial.length(70.0))
        assertEquals("12 ft", imperial.length(3.65))
        assertEquals("1,210,000 lb", imperial.mass(549.0))
        assertEquals("50,300 lb", imperial.payload(22800.0))
        assertEquals("1,710,000 lbf", imperial.thrust(7607.0))
        assertEquals("357 mi", imperial.distance(574.0))
    }

    @Test
    fun aTurnaroundReadsInTheTwoLargestUnits() {
        assertEquals("46 d 22 h", metric.turnaround(4_054_586))
        assertEquals("1 d 1 h", metric.turnaround(90_000))
        assertEquals("1 d", metric.turnaround(86_400))
        assertEquals("5 h 12 min", metric.turnaround(18_720))
        assertEquals("38 min", metric.turnaround(2_311))
        assertEquals("<1 min", metric.turnaround(59))
    }

    @Test
    fun aDateReadsInTheLocalesFormAndAnUnreadableOneIsNull() {
        assertEquals("May 11, 2018", imperial.date("2018-05-11"))
        assertEquals("11 May 2018", metric.date("2018-05-11"))
        assertNull(metric.date("last spring"))
        assertNull(metric.date(null))
    }
}
