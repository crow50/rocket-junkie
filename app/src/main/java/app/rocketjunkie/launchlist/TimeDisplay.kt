package app.rocketjunkie.launchlist

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * How times are written. Hour-or-better times are converted to the phone's [zone] and [locale].
 * Day-and-coarser times are a calendar date as given (the UTC date): no time, no zone conversion,
 * so a coarse date can never shift to a different day on the phone.
 */
class TimeDisplay(private val locale: Locale, private val zone: ZoneId) {
    private val dateTimeFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone)
    private val zoneName = DateTimeFormatter.ofPattern("z", locale).withZone(zone)
    private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(ZoneOffset.UTC)
    private val monthYear = DateTimeFormatter.ofPattern("LLLL yyyy", locale).withZone(ZoneOffset.UTC)
    private val year = DateTimeFormatter.ofPattern("yyyy", locale).withZone(ZoneOffset.UTC)

    /** An hour-or-better target time in the phone's zone, with the zone's short name. */
    fun dateTime(t: Instant): String = "${dateTimeFormat.format(t)} ${zoneName.format(t)}"

    private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)

    /** Just the time of an hour-or-better target, where the date is already on screen. */
    fun timeOfDay(t: Instant): String = "${timeFormat.format(t)} ${zoneName.format(t)}"

    /** Month and day for a date tile. A coarse date is its UTC calendar date, as everywhere. */
    fun tile(t: Instant, coarse: Boolean): Pair<String, String> {
        val on = if (coarse) ZoneOffset.UTC else zone
        return DateTimeFormatter.ofPattern("MMM", locale).withZone(on).format(t).uppercase(locale) to
            DateTimeFormatter.ofPattern("d", locale).withZone(on).format(t)
    }

    /** A Day-precision (or coarser) date: the UTC calendar date as given. */
    fun utcDate(t: Instant): String = dateFormat.format(t)

    private val localDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(zone)

    /** The day in the phone's zone, as in `Oct 31, 2026`. */
    fun date(t: Instant): String = localDateFormat.format(t)

    /** "NET March 2027" for a Date TBD Launch, or null when we have nothing trustworthy to say. */
    fun dateTbdLabel(precision: String?, target: Instant?): String? {
        if (target == null) return null
        return when (precision?.trim()?.lowercase()) {
            "month" -> "NET ${monthYear.format(target)}"
            "week", "fortnight" -> "NET ${utcDate(target)}"
            "year" -> "NET ${year.format(target)}"
            else -> null
        }
    }

    companion object {
        /** "02:03:04", or "2d 02:03:04" from a day up. Never negative. */
        fun countdown(remaining: Duration): String {
            val total = maxOf(0L, remaining.seconds)
            val days = total / 86_400
            val h = total % 86_400 / 3600
            val m = total % 3600 / 60
            val s = total % 60
            val clock = "%02d:%02d:%02d".format(Locale.ROOT, h, m, s)
            return if (days > 0) "${days}d $clock" else clock
        }
    }
}

/** The data age as the unit and amount the screen words ("Updated 12 min ago"). */
data class AgeLabel(val unit: Unit, val amount: Long) {
    enum class Unit { JUST_NOW, MINUTES, HOURS, DAYS }

    companion object {
        fun of(age: Duration): AgeLabel {
            val minutes = age.toMinutes()
            return when {
                minutes < 1 -> AgeLabel(Unit.JUST_NOW, 0)
                minutes < 120 -> AgeLabel(Unit.MINUTES, minutes)
                age.toHours() < 48 -> AgeLabel(Unit.HOURS, age.toHours())
                else -> AgeLabel(Unit.DAYS, age.toDays())
            }
        }
    }
}
