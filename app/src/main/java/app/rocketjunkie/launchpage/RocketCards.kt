package app.rocketjunkie.launchpage

import android.content.res.Resources
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.greatCircleKm
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Which heading a card of the rocket's detail sits under. */
enum class RocketSection { ROCKET, LANDING }

/** One card on the Launch page: a small [label], an optional bold [title], and the lines under them. */
data class RocketCard(val section: RocketSection, val label: String, val title: String?, val lines: List<String>)

/**
 * The cards the Launch page draws for a rocket (issue #60): its specifications, each booster, and each
 * landing. A value the API does not give leaves its line out, and a card with nothing to say is not
 * drawn, so nothing is shown as zero or as a guess.
 */
fun rocketCards(
    detail: ApiRocketDetail,
    format: RocketFormat,
    display: TimeDisplay,
    resources: Resources,
    /** The Launch has lifted off, so a landing with no outcome is one LL2 has not reported, not one still to come. */
    launched: Boolean = false,
    /** The Pad's position, to tell a landing at the launch site from one elsewhere (#16). */
    pad: GeoPoint? = null,
    /** Today, to tell a rocket type's first launch that has happened from one still planned (#176). */
    today: LocalDate = LocalDate.now(),
): List<RocketCard> {
    fun s(id: Int, vararg args: Any) = resources.getString(id, *args)
    val cards = mutableListOf<RocketCard>()

    detail.vehicle?.let { v ->
        val lines = listOfNotNull(
            both(v.lengthM, v.diameterM, { s(R.string.rocket_size, format.length(it.first), format.length(it.second)) },
                { s(R.string.rocket_size_length, format.length(it)) }, { s(R.string.rocket_size_diameter, format.length(it)) }),
            both(v.liftoffMassT, v.thrustKn, { s(R.string.rocket_power, format.mass(it.first), format.thrust(it.second)) },
                { s(R.string.rocket_mass, format.mass(it)) }, { s(R.string.rocket_thrust, format.thrust(it)) }),
            both(v.leoCapacityKg, v.gtoCapacityKg, { s(R.string.rocket_capacity, format.payload(it.first), format.payload(it.second)) },
                { s(R.string.rocket_capacity_leo, format.payload(it)) }, { s(R.string.rocket_capacity_gto, format.payload(it)) }),
            reuse(v, resources),
            firstLaunch(v, format, resources, today),
            v.totalLaunches?.let { total ->
                val launches = resources.getQuantityString(R.plurals.rocket_launches, total, total)
                v.successfulLaunches?.let { s(R.string.rocket_launches_successful, launches, it) } ?: launches
            },
            if (v.successfulLandings != null && (v.attemptedLandings ?: 0) > 0) s(R.string.rocket_landings, v.successfulLandings, v.attemptedLandings!!) else null,
        )
        if (lines.isNotEmpty()) cards += RocketCard(RocketSection.ROCKET, s(R.string.rocket_specs), null, lines)
    }

    val boosters = detail.boosters.orEmpty()
    for (b in boosters) {
        val flights = b.flights?.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.booster_flown, it, it) }
        val record = if (b.successfulLandings != null && (b.attemptedLandings ?: 0) > 0) {
            if (flights != null) s(R.string.booster_record, flights, b.successfulLandings, b.attemptedLandings!!) else null
        } else {
            flights
        }
        val lines = listOfNotNull(
            when {
                // "First flight" only where nothing says otherwise: a later flight number wins.
                b.reused == false && (b.flightNumber == null || b.flightNumber == 1) -> s(R.string.booster_first_flight)
                b.flightNumber != null && b.reused == true -> s(R.string.booster_flight_reused, b.flightNumber)
                b.flightNumber != null -> s(R.string.booster_flight, b.flightNumber)
                b.reused == true -> s(R.string.booster_reused)
                else -> null
            },
            b.previousFlightDate?.let { date ->
                val day = display.date(date)
                b.turnaroundSeconds?.let { s(R.string.booster_last_flew, day, format.turnaround(it)) } ?: s(R.string.booster_last_flew_only, day)
            },
            record,
        )
        if (b.serialNumber != null || lines.isNotEmpty()) cards += RocketCard(RocketSection.ROCKET, boosterLabel(b.type, resources), b.serialNumber, lines)
    }

    fun landingCard(l: ApiLanding, label: String) {
        val lines = listOfNotNull(
            l.type?.let { type -> type.abbrev?.let { s(R.string.landing_type, type.name, it) } ?: type.name },
            when {
                l.success == true -> s(R.string.landing_landed)
                l.success == false -> s(R.string.landing_failed)
                l.attempt == false -> s(R.string.landing_none)
                l.attempt == true -> s(if (launched) R.string.landing_unreported else R.string.landing_planned)
                else -> null
            },
            l.downrangeKm?.let { s(R.string.landing_downrange, format.distance(it)) },
        ) + landingSky(l, pad, display, resources)
        if (l.location != null || lines.isNotEmpty()) cards += RocketCard(RocketSection.LANDING, label, l.location?.name, lines)
    }
    for (b in boosters) {
        val l = b.landing ?: continue
        // With more than one landing, each is named for what lands (a ship's own landing makes the booster's one of two).
        val several = boosters.size > 1 || detail.spacecraft.orEmpty().any { it.landing != null }
        landingCard(l, if (several && b.serialNumber != null) s(R.string.landing_label_for, b.serialNumber) else s(R.string.landing_label))
    }
    // The ship's own landing, under the booster's, named for the ship, never as a booster (#177).
    for (c in detail.spacecraft.orEmpty()) {
        val l = c.landing ?: continue
        val named = c.name ?: c.serialNumber
        landingCard(l, if (named != null) s(R.string.landing_label_for, named) else s(R.string.landing_label))
    }
    return cards
}

/**
 * The cloud over a landing site (#16), as lines under its card. A site within a kilometre of the Pad is the launch site, whose cloud is
 * already given with the Visibility sheet, so it says so and adds no second reading of the same place. A site with no forecast, or none
 * to place (a drone ship has no coordinates), says nothing.
 */
private fun landingSky(l: ApiLanding, pad: GeoPoint?, display: TimeDisplay, resources: Resources): List<String> {
    val at = l.position
    if (at != null && pad != null && greatCircleKm(at, pad) <= SAME_PLACE_KM) return listOf(resources.getString(R.string.landing_at_pad))
    val w = l.weather ?: return emptyList()
    return listOfNotNull(
        resources.getString(R.string.landing_sky, w.skyCoverPercent, w.source, display.timeOfDay(w.forecastFor)),
        w.credit,
    )
}

/** Places this close are one place (the Worker's rule for sharing a forecast). */
private const val SAME_PLACE_KM = 1.0

private fun boosterLabel(type: String?, resources: Resources): String = when (type) {
    "Core" -> resources.getString(R.string.booster_core)
    "Strap-on Booster" -> resources.getString(R.string.booster_side)
    null -> resources.getString(R.string.booster_generic)
    else -> type
}

/** Whether the rocket is flown again: its own line, so nothing else reads as being about this vehicle (#176). */
private fun reuse(v: RocketVehicle, resources: Resources): String? = when (v.reusable) {
    true -> resources.getString(R.string.rocket_reusable)
    false -> resources.getString(R.string.rocket_single_use)
    null -> null
}

/**
 * When this type of rocket first launched, on its own line and named as the type's, not this vehicle's (#176). A date still ahead
 * (LL2 lists a planned first launch for a new type) says so instead of "launched".
 */
private fun firstLaunch(v: RocketVehicle, format: RocketFormat, resources: Resources, today: LocalDate): String? {
    val date = format.date(v.maidenFlight) ?: return null
    val ahead = try {
        LocalDate.parse(v.maidenFlight).isAfter(today)
    } catch (e: DateTimeParseException) {
        false
    }
    return resources.getString(if (ahead) R.string.rocket_first_launch_planned else R.string.rocket_first_launched, date)
}

/** Two values read as one line, or whichever one there is, or nothing. */
private fun <T : Any> both(a: T?, b: T?, together: (Pair<T, T>) -> String, onlyA: (T) -> String, onlyB: (T) -> String): String? = when {
    a != null && b != null -> together(a to b)
    a != null -> onlyA(a)
    b != null -> onlyB(b)
    else -> null
}
