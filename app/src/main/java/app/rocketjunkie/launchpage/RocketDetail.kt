package app.rocketjunkie.launchpage

import app.rocketjunkie.launchlist.PadWeather
import app.rocketjunkie.visibility.GeoPoint
import java.time.Instant

/**
 * A Launch's rocket as the read API gives it (issue #60, docs/api.md): the configuration, the boosters
 * and their landings, with where they came from. Present only once the Launch has had a detailed lookup.
 * Every value is as Launch Library 2 gave it, and null where it gave none: nothing is filled in.
 */
data class ApiRocketDetail(
    /** Null when the configuration could not be read. */
    val vehicle: RocketVehicle?,
    /** One entry per stage, in the API's order. Null when LL2 said nothing of stages, empty when it listed none. */
    val boosters: List<ApiBooster>?,
    /** The spacecraft stages that land (#177): Starship's ship, a Dragon's splashdown. Null when the API has none to say (an older Worker). */
    val spacecraft: List<ApiSpacecraft>? = null,
    val provenance: Provenance,
)

/** A spacecraft stage with its own landing (#177): `Ship 43` returning to Starbase. */
data class ApiSpacecraft(val name: String?, val serialNumber: String?, val landing: ApiLanding?)

data class RocketVehicle(
    val fullName: String?,
    val variant: String?,
    val reusable: Boolean?,
    val lengthM: Double?,
    val diameterM: Double?,
    /** Liftoff mass, in tonnes. */
    val liftoffMassT: Double?,
    /** Thrust at liftoff, in kilonewtons. */
    val thrustKn: Double?,
    val leoCapacityKg: Double?,
    val gtoCapacityKg: Double?,
    /** The date of the first flight, `yyyy-MM-dd` as given. */
    val maidenFlight: String?,
    val totalLaunches: Int?,
    val successfulLaunches: Int?,
    val failedLaunches: Int?,
    val attemptedLandings: Int?,
    val successfulLandings: Int?,
)

/** A name with an abbreviation, as LL2 gives them: where a booster lands, or what kind of landing. */
data class Named(val name: String, val abbrev: String?)

data class ApiLanding(
    /** Whether a landing is planned; null if LL2 does not say. */
    val attempt: Boolean?,
    /** The outcome; null until LL2 gives one. */
    val success: Boolean?,
    val description: String?,
    val downrangeKm: Double?,
    val location: Named?,
    /** Where it lands, when the API gives coordinates (a landing zone does; a drone ship moves and has none) (#16). */
    val position: GeoPoint? = null,
    val type: Named?,
    /** The forecast sky cover at the landing site for the Launch's Target time, from our Worker; null when there is none. */
    val weather: PadWeather? = null,
)

data class ApiBooster(
    /** `Core`, `Strap-on Booster`, or a type not seen before. */
    val type: String?,
    val reused: Boolean?,
    /** Which flight of this booster the Launch is. */
    val flightNumber: Int?,
    val serialNumber: String?,
    val previousFlightDate: Instant?,
    /** Time since its previous flight, in seconds. */
    val turnaroundSeconds: Long?,
    /** The booster's own record. */
    val flights: Int?,
    val attemptedLandings: Int?,
    val successfulLandings: Int?,
    val landing: ApiLanding?,
)
