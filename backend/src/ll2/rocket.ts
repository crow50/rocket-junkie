// The rocket of a Launch Library 2 `detailed` launch (issue #60): its configuration, its boosters'
// reuse and their landings. At `normal` LL2 gives only the configuration's name, so everything here
// arrives with the detailed lookups of ADR-0006. Values are as LL2 gives them, in its units, and a
// value that is missing or of another type is null: this never guesses.

import { isPlace } from "../weather/place";
import { isObj, str } from "./shape";

export interface RocketVehicle {
  fullName: string | null;
  variant: string | null;
  reusable: boolean | null;
  lengthM: number | null;
  diameterM: number | null;
  /** Liftoff mass, in tonnes. */
  liftoffMassT: number | null;
  /** Thrust at liftoff, in kilonewtons. */
  thrustKn: number | null;
  leoCapacityKg: number | null;
  gtoCapacityKg: number | null;
  /** The date of the first flight, as given. */
  maidenFlight: string | null;
  totalLaunches: number | null;
  successfulLaunches: number | null;
  failedLaunches: number | null;
  attemptedLandings: number | null;
  successfulLandings: number | null;
}

/** A named thing with an abbreviation, both as LL2 gives them: where a booster lands, or how. */
export interface Named {
  name: string;
  abbrev: string | null;
}

export interface Landing {
  /** Whether a landing is planned; null if LL2 does not say. */
  attempt: boolean | null;
  /** The outcome, null until LL2 gives one. */
  success: boolean | null;
  description: string | null;
  downrangeKm: number | null;
  location: Named | null;
  /** Where it lands, when LL2 gives coordinates: a landing zone on land has them, a drone ship (it moves) does not (#16). */
  latitude: number | null;
  longitude: number | null;
  type: Named | null;
}

export interface Booster {
  /** `Core`, `Strap-on Booster`, or a type not seen before. */
  type: string | null;
  reused: boolean | null;
  /** Which flight of this booster this Launch is. */
  flightNumber: number | null;
  serialNumber: string | null;
  previousFlightDate: string | null;
  /** Time since its previous flight, in seconds. */
  turnaroundSeconds: number | null;
  /** The booster's own record. */
  flights: number | null;
  attemptedLandings: number | null;
  successfulLandings: number | null;
  landing: Landing | null;
}

/** The spacecraft (or Starship's ship) a Launch flies, with its own landing (#177): `Ship 43` returning to Starbase, a Dragon's splashdown. */
export interface SpacecraftStage {
  /** The spacecraft's name, as LL2 gives it ("Ship 43"). */
  name: string | null;
  serialNumber: string | null;
  landing: Landing | null;
}

export interface RocketDetail {
  /** Null when the configuration could not be read. */
  vehicle: RocketVehicle | null;
  /** Null when LL2 says nothing about stages; empty when it lists none. */
  boosters: Booster[] | null;
  /** The spacecraft stages that have a landing: null when LL2 says nothing about them; empty when none lands. */
  spacecraft: SpacecraftStage[] | null;
}

type Obj = Record<string, unknown>;
const num = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) ? v : null);
const positive = (n: number | null): number | null => (n !== null && n > 0 ? n : null);
const bool = (v: unknown): boolean | null => (typeof v === "boolean" ? v : null);

/** Whole seconds of an ISO 8601 duration in days and smaller (`P46DT22H16M26S`); null for any other. */
export function isoDurationSeconds(v: unknown): number | null {
  if (typeof v !== "string") return null;
  const m = v.match(/^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$/);
  if (!m || v === "P" || v.endsWith("T")) return null;
  const [d, h, min, s] = [m[1], m[2], m[3], m[4]].map((x) => (x === undefined ? 0 : Number(x)));
  return Math.floor(d * 86_400 + h * 3_600 + min * 60 + s);
}

const named = (v: unknown): Named | null => {
  if (!isObj(v)) return null;
  const name = str(v.name);
  return name === null ? null : { name, abbrev: str(v.abbrev) };
};

function vehicle(configuration: unknown): RocketVehicle | null {
  if (!isObj(configuration) || (str(configuration.full_name) ?? str(configuration.name)) === null) return null;
  const c = configuration;
  return {
    fullName: str(c.full_name) ?? str(c.name),
    variant: str(c.variant),
    reusable: bool(c.reusable),
    lengthM: num(c.length),
    diameterM: num(c.diameter),
    liftoffMassT: num(c.launch_mass),
    thrustKn: num(c.to_thrust),
    leoCapacityKg: num(c.leo_capacity),
    gtoCapacityKg: num(c.gto_capacity),
    maidenFlight: str(c.maiden_flight),
    totalLaunches: num(c.total_launch_count),
    successfulLaunches: num(c.successful_launches),
    failedLaunches: num(c.failed_launches),
    attemptedLandings: num(c.attempted_landings),
    successfulLandings: num(c.successful_landings),
  };
}

/** The coordinates of a landing location, both or neither. */
function coordinates(v: unknown): { latitude: number | null; longitude: number | null } {
  const none = { latitude: null, longitude: null };
  if (!isObj(v)) return none;
  const latitude = num(v.latitude);
  const longitude = num(v.longitude);
  return latitude !== null && longitude !== null && isPlace(latitude, longitude) ? { latitude, longitude } : none;
}

function landing(v: unknown): Landing | null {
  if (!isObj(v)) return null;
  return {
    attempt: bool(v.attempt),
    success: bool(v.success),
    description: str(v.description),
    downrangeKm: num(v.downrange_distance),
    location: named(v.landing_location),
    ...coordinates(v.landing_location),
    type: named(v.type),
  };
}

function booster(stage: Obj): Booster {
  const launcher = isObj(stage.launcher) ? stage.launcher : {};
  return {
    type: str(stage.type),
    reused: bool(stage.reused),
    flightNumber: num(stage.launcher_flight_number),
    serialNumber: str(launcher.serial_number),
    previousFlightDate: str(stage.previous_flight_date),
    // A zero duration is LL2's blank, not a turnaround.
    turnaroundSeconds: positive(isoDurationSeconds(stage.turn_around_time)),
    flights: num(launcher.flights),
    attemptedLandings: num(launcher.attempted_landings),
    successfulLandings: num(launcher.successful_landings),
    landing: landing(stage.landing),
  };
}

function spacecraftStage(stage: Obj): SpacecraftStage {
  const spacecraft = isObj(stage.spacecraft) ? stage.spacecraft : {};
  return { name: str(spacecraft.name), serialNumber: str(spacecraft.serial_number), landing: landing(stage.landing) };
}

/** What a launch object says of its rocket; null when it has no rocket. */
export function rocketDetailOf(raw: Obj): RocketDetail | null {
  const rocket = raw.rocket;
  if (!isObj(rocket)) return null;
  return {
    vehicle: vehicle(rocket.configuration),
    boosters: Array.isArray(rocket.launcher_stage) ? rocket.launcher_stage.filter(isObj).map(booster) : null,
    // Only a stage that has a landing is kept: a spacecraft that stays in orbit or burns up is not a landing.
    spacecraft: Array.isArray(rocket.spacecraft_stage)
      ? rocket.spacecraft_stage.filter(isObj).map(spacecraftStage).filter((s) => s.landing !== null)
      : null,
  };
}
