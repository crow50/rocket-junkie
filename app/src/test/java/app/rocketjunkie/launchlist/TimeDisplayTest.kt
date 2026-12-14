package app.rocketjunkie.launchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Seam: how times and dates are written. */
class TimeDisplayTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    // 2026-12-14T15:00Z is midnight the next day in Tokyo and 07:00 in Los Angeles.
    private val hourPrecision = Instant.parse("2026-12-14T15:00:00Z")
    private val dayPrecision = Instant.parse("2026-12-20T00:00:00Z")

    @Test
    fun anHourOrBetterTimeIsShownInThePhonesZone() {
        val la = TimeDisplay(Locale.US, losAngeles).dateTime(hourPrecision)
        val tk = TimeDisplay(Locale.US, tokyo).dateTime(hourPrecision)
        assertTrue(la, la.startsWith("Dec 14, 2026") && la.contains("7:00") && la.endsWith("PST"))
        assertTrue(tk, tk.startsWith("Dec 15, 2026") && tk.contains("12:00"))
    }

    @Test
    fun anHourOrBetterTimeFollowsThePhonesLocale() {
        val us = TimeDisplay(Locale.US, ZoneId.of("UTC")).dateTime(hourPrecision)
        val de = TimeDisplay(Locale.GERMANY, ZoneId.of("UTC")).dateTime(hourPrecision)
        assertTrue(us, us.contains("PM") || us.contains("PM".lowercase()))
        assertTrue(de, de.contains("14.12.2026") && de.contains("15:00"))
    }

    @Test
    fun aDayOrCoarserDateIsTheUtcDateAsGivenInAnyZone() {
        // 00:00 UTC on the 20th is still the 19th in Los Angeles. It must not show as the 19th.
        for (zone in listOf(losAngeles, tokyo, ZoneId.of("UTC"), ZoneId.of("Pacific/Honolulu"))) {
            assertEquals(zone.id, "Dec 20, 2026", TimeDisplay(Locale.US, zone).utcDate(dayPrecision))
        }
    }

    @Test
    fun aDayDateCarriesNoTimeOrZone() {
        val text = TimeDisplay(Locale.US, losAngeles).utcDate(dayPrecision)
        assertTrue(text, !text.contains(":") && !text.contains("PST") && !text.contains("UTC"))
    }

    @Test
    fun aDateTbdLaunchIsShownAsGiven() {
        val display = TimeDisplay(Locale.US, losAngeles)
        val march = Instant.parse("2027-03-01T00:00:00Z")
        assertEquals("NET March 2027", display.dateTbdLabel("Month", march))
        // The first of the month is still March in Los Angeles' past: it must not become February.
        assertEquals("NET March 2027", TimeDisplay(Locale.US, losAngeles).dateTbdLabel("month", march))
        assertEquals("NET 2028", display.dateTbdLabel("Year", Instant.parse("2028-01-01T00:00:00Z")))
    }

    @Test
    fun anUnrecognisedOrMissingDateSaysNothingRatherThanGuess() {
        val display = TimeDisplay(Locale.US, losAngeles)
        assertNull(display.dateTbdLabel("Sometime Soon", Instant.parse("2027-01-10T00:00:00Z")))
        assertNull(display.dateTbdLabel("Month", null))
    }

    @Test
    fun countdownsReadAsClocksAndNeverGoNegative() {
        assertEquals("02:03:04", TimeDisplay.countdown(Duration.ofSeconds(2 * 3600 + 3 * 60 + 4)))
        assertEquals("2d 00:00:09", TimeDisplay.countdown(Duration.ofDays(2).plusSeconds(9)))
        assertEquals("00:00:00", TimeDisplay.countdown(Duration.ofSeconds(-5)))
    }

    @Test
    fun dataAgeIsWordedInTheLargestSensibleUnit() {
        assertEquals(AgeLabel(AgeLabel.Unit.JUST_NOW, 0), AgeLabel.of(Duration.ofSeconds(59)))
        assertEquals(AgeLabel(AgeLabel.Unit.MINUTES, 12), AgeLabel.of(Duration.ofMinutes(12).plusSeconds(40)))
        assertEquals(AgeLabel(AgeLabel.Unit.MINUTES, 119), AgeLabel.of(Duration.ofMinutes(119)))
        assertEquals(AgeLabel(AgeLabel.Unit.HOURS, 5), AgeLabel.of(Duration.ofHours(5).plusMinutes(30)))
        assertEquals(AgeLabel(AgeLabel.Unit.DAYS, 3), AgeLabel.of(Duration.ofDays(3).plusHours(2)))
    }
}
