// Keeps `place_weather` current for the places of upcoming Launches (issue #16): their pads, and the landing sites of their boosters
// that have coordinates (a landing zone on land; a drone ship moves and has none). One tiny read per tick says whether anything is
// due; only then does it look for places and call a weather service. Coordinates within a kilometre are one place (place.ts), so a
// pad and a landing site that are the same place are one forecast, one fetch and one row.

import { liveLaunchSql } from "../launch-queries";
import { type Forecast, type WeatherRequestInit } from "./forecast";
import { metNorwayForecast } from "./metno";
import { inNwsArea, nwsForecast } from "./nws";
import { isPlace, placeKey, samePlace } from "./place";

const MINUTE = 60_000;
const NEXT_DUE = "weather_next_due";

export interface WeatherSettings {
  enabled: boolean;
  /** Pads of Launches within this many days get a forecast. */
  days: number;
  /** Forecasts fetched per tick, so a tick stays well inside the Worker's subrequest limit. */
  perTick: number;
  userAgent: string;
}

/** From the Worker's environment. Off with WEATHER_FORECASTS="off". */
export function weatherSettings(env: Record<string, unknown>): WeatherSettings {
  const text = (k: string) => (typeof env[k] === "string" ? (env[k] as string) : "");
  const number = (k: string, fallback: number) => {
    const n = Number(text(k));
    return text(k) !== "" && Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
  };
  return {
    enabled: text("WEATHER_FORECASTS").toLowerCase() !== "off",
    days: number("WEATHER_DAYS", 7),
    perTick: number("WEATHER_PADS_PER_TICK", 3),
    userAgent: `${text("APP_NAME") || "RocketJunkie"}/${text("VERSION") || "dev"} (${text("CONTACT_URL")})`,
  };
}

export interface WeatherReport {
  idle: boolean;
  fetched: number;
  failed: number;
}

interface Place {
  key: string;
  latitude: number;
  longitude: number;
  /** The Target time of the soonest Launch that wants it, to fetch the nearest first. */
  soonest: string;
}

/** The forecast for a place: from the Service in its area, from MET Norway anywhere else or when the Service does not cover it. */
async function forecastFor(init: WeatherRequestInit, pad: Place, days: number): Promise<Forecast> {
  if (inNwsArea(pad.latitude, pad.longitude)) {
    const nws = await nwsForecast(init, pad.latitude, pad.longitude, days);
    if (nws !== null) return nws;
  }
  return metNorwayForecast(init, pad.latitude, pad.longitude, days);
}

export async function refreshWeather(deps: {
  db: D1Database;
  fetch: typeof fetch;
  now: () => number;
  settings: WeatherSettings;
  log?: (event: string, data: Record<string, unknown>) => void;
}): Promise<WeatherReport> {
  const { db, settings } = deps;
  const log = deps.log ?? ((event, data) => console.log(JSON.stringify({ event, ...data })));
  const now = deps.now();
  const idle: WeatherReport = { idle: true, fetched: 0, failed: 0 };
  // Without a contact URL the services would get a User-Agent that does not name us, which both forbid.
  if (!settings.enabled || settings.userAgent.endsWith("()")) return idle;

  const due = await db.prepare("SELECT value FROM poll_state WHERE key = ?").bind(NEXT_DUE).first<string>("value");
  if (due !== null && now < Date.parse(due)) return idle;

  const from = new Date(now).toISOString();
  const to = new Date(now + settings.days * 24 * 60 * MINUTE).toISOString();
  const wanted = await placesWanted(db, from, to);
  const held = (await db.prepare("SELECT place, latitude, longitude, expires_at FROM place_weather").all<{ place: string; latitude: number; longitude: number; expires_at: string }>()).results;
  // A place already held (within a kilometre) is refreshed under its own key, so it never gets a second row.
  const pads = wanted
    .map((p) => ({ ...p, key: samePlace(held, p.latitude, p.longitude)?.place ?? p.key, expires: samePlace(held, p.latitude, p.longitude)?.expires_at ?? "" }))
    .filter((p) => p.expires <= from)
    .slice(0, settings.perTick);

  const init: WeatherRequestInit = { fetch: deps.fetch, userAgent: settings.userAgent, now: deps.now };
  let fetched = 0;
  let failed = 0;
  for (const pad of pads) {
    try {
      const forecast = await forecastFor(init, pad, settings.days);
      await db
        .prepare(
          `INSERT INTO place_weather (place, latitude, longitude, source, source_url, retrieved_at, expires_at, series) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT (place) DO UPDATE SET latitude = excluded.latitude, longitude = excluded.longitude, source = excluded.source,
             source_url = excluded.source_url, retrieved_at = excluded.retrieved_at, expires_at = excluded.expires_at, series = excluded.series`,
        )
        .bind(pad.key, pad.latitude, pad.longitude, forecast.source, forecast.sourceUrl, new Date(forecast.retrievedAt).toISOString(), new Date(forecast.expiresAt).toISOString(), JSON.stringify(forecast.points))
        .run();
      fetched++;
    } catch (err) {
      // The old forecast, if any, stays; a pad with none stays unknown, which keeps Visibility capped.
      failed++;
      log("weather-failed", { place: pad.key, error: err instanceof Error ? err.message : "unknown" });
    }
  }

  // Try again soon after a failure or when more pads are waiting; otherwise when the first forecast expires, within the hour.
  let next = now + 60 * MINUTE;
  if (failed > 0) next = now + 15 * MINUTE;
  else if (pads.length >= settings.perTick) next = now + MINUTE;
  else {
    const soonest = await db
      .prepare("SELECT MIN(expires_at) AS e FROM place_weather")
      .first<string>("e");
    if (soonest !== null) next = Math.min(next, Math.max(Date.parse(soonest), now + MINUTE));
  }
  await db
    .prepare("INSERT INTO poll_state (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")
    .bind(NEXT_DUE, new Date(next).toISOString())
    .run();
  if (fetched > 0 || failed > 0) log("weather", { fetched, failed });
  return { idle: false, fetched, failed };
}

/**
 * The places that want a forecast, each once, soonest Launch first: the pads of upcoming Launches in the window, and the landing
 * sites of their boosters that have coordinates. Where a pad and a landing site are the same place (Starship returning to its
 * tower, say) they are one entry, so there is one fetch and one stored row.
 */
export async function placesWanted(db: D1Database, from: string, to: string): Promise<Place[]> {
  const upcoming = `FROM launch l
       JOIN launch_poll_state s ON s.launch_id = l.id
       WHERE s.upcoming = 1 AND ${liveLaunchSql("l")}
         AND l.target_time IS NOT NULL AND l.target_time >= ? AND l.target_time <= ?`;
  const places: Place[] = [];
  const add = (latitude: number | null, longitude: number | null, soonest: string) => {
    if (latitude === null || longitude === null || !isPlace(latitude, longitude)) return;
    const held = samePlace(places, latitude, longitude);
    if (held === undefined) places.push({ key: placeKey(latitude, longitude), latitude, longitude, soonest });
    else if (soonest < held.soonest) held.soonest = soonest;
  };
  const pads = await db
    .prepare(`SELECT p.latitude, p.longitude, l.target_time AS soonest ${upcoming.replace("WHERE", "JOIN pad p ON p.id = l.pad_id WHERE")}`)
    .bind(from, to)
    .all<{ latitude: number | null; longitude: number | null; soonest: string }>();
  for (const r of pads.results) add(r.latitude, r.longitude, r.soonest);
  const rockets = await db
    .prepare(`SELECT d.boosters, l.target_time AS soonest ${upcoming.replace("WHERE", "JOIN launch_rocket_detail d ON d.launch_id = l.id WHERE")} AND d.boosters IS NOT NULL`)
    .bind(from, to)
    .all<{ boosters: string; soonest: string }>();
  for (const r of rockets.results) {
    for (const landing of landingsOf(r.boosters)) add(landing.latitude, landing.longitude, r.soonest);
  }
  return places.sort((a, b) => (a.soonest < b.soonest ? -1 : a.soonest > b.soonest ? 1 : a.key < b.key ? -1 : 1));
}

/** The landings, with their coordinates, in a stored `boosters` JSON; one that cannot be read has none. */
export function landingsOf(boosters: string): Array<{ latitude: number | null; longitude: number | null }> {
  try {
    const list = JSON.parse(boosters) as Array<{ landing?: { attempt?: boolean | null; latitude?: number | null; longitude?: number | null } | null }>;
    if (!Array.isArray(list)) return [];
    return list.flatMap((b) => {
      const l = b?.landing;
      // A landing LL2 says is not planned has no weather to want.
      return l && l.attempt !== false ? [{ latitude: l.latitude ?? null, longitude: l.longitude ?? null }] : [];
    });
  } catch {
    return [];
  }
}
