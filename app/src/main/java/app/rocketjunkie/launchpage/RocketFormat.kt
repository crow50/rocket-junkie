package app.rocketjunkie.launchpage

import java.math.BigDecimal
import java.math.MathContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale

enum class Units {
    METRIC,
    IMPERIAL,
    ;

    companion object {
        /** Feet and pounds where people use them (the United States, Liberia, Myanmar); metric everywhere else. */
        fun of(locale: Locale): Units = if (locale.country in setOf("US", "LR", "MM")) IMPERIAL else METRIC
    }
}

/**
 * How a rocket's numbers read on the Launch page (issue #60). The API gives metres, tonnes, kilonewtons,
 * kilograms and kilometres; imperial values are converted and rounded to three significant figures, so
 * a conversion never claims more precision than LL2's number had.
 */
class RocketFormat(private val locale: Locale, private val units: Units = Units.of(locale)) {
    private val whole = NumberFormat.getIntegerInstance(locale).apply { maximumFractionDigits = 0 }
    private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

    fun length(metres: Double): String = when (units) {
        Units.METRIC -> "${decimal(metres, 2)} m"
        Units.IMPERIAL -> "${figures(metres * FEET_PER_METRE)} ft"
    }

    /** Liftoff mass, from tonnes. */
    fun mass(tonnes: Double): String = when (units) {
        Units.METRIC -> "${decimal(tonnes, 1)} t"
        Units.IMPERIAL -> "${figures(tonnes * 1000 * POUNDS_PER_KILOGRAM)} lb"
    }

    fun payload(kilograms: Double): String = when (units) {
        Units.METRIC -> "${whole.format(kilograms)} kg"
        Units.IMPERIAL -> "${figures(kilograms * POUNDS_PER_KILOGRAM)} lb"
    }

    fun thrust(kilonewtons: Double): String = when (units) {
        Units.METRIC -> "${whole.format(kilonewtons)} kN"
        Units.IMPERIAL -> "${figures(kilonewtons * POUNDS_FORCE_PER_KILONEWTON)} lbf"
    }

    fun distance(kilometres: Double): String = when (units) {
        Units.METRIC -> "${whole.format(kilometres)} km"
        Units.IMPERIAL -> "${figures(kilometres * MILES_PER_KILOMETRE)} mi"
    }

    /** A distance said as "about": whole kilometres or miles, never less than one. */
    fun aboutDistance(kilometres: Double): String = when (units) {
        Units.METRIC -> "${whole.format(maxOf(1.0, kilometres))} km"
        Units.IMPERIAL -> "${whole.format(maxOf(1.0, kilometres * MILES_PER_KILOMETRE))} mi"
    }

    /** The two largest units of a duration: `46 d 22 h`, `5 h 12 min`, `38 min`. */
    fun turnaround(seconds: Long): String {
        val days = seconds / 86_400
        val hours = seconds % 86_400 / 3_600
        val minutes = seconds % 3_600 / 60
        return when {
            days > 0 -> if (hours > 0) "$days d $hours h" else "$days d"
            hours > 0 -> if (minutes > 0) "$hours h $minutes min" else "$hours h"
            minutes > 0 -> "$minutes min"
            else -> "<1 min"
        }
    }

    /** A `yyyy-MM-dd` date in the locale's own form; null if it is not one. */
    fun date(isoDate: String?): String? = try {
        isoDate?.let { dateFormat.format(LocalDate.parse(it)) }
    } catch (e: DateTimeParseException) {
        null
    }

    /** At most [places] decimals, none trailing. */
    private fun decimal(value: Double, places: Int): String =
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = places; minimumFractionDigits = 0 }.format(value)

    /** Three significant figures, with the locale's digit grouping. */
    private fun figures(value: Double): String {
        val rounded = BigDecimal(value).round(MathContext(3))
        return NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2; minimumFractionDigits = 0 }.format(rounded)
    }

    private companion object {
        const val FEET_PER_METRE = 3.28084
        const val POUNDS_PER_KILOGRAM = 2.20462
        const val POUNDS_FORCE_PER_KILONEWTON = 224.809
        const val MILES_PER_KILOMETRE = 0.621371
    }
}
