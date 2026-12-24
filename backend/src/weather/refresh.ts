// Keeps `pad_weather` current for the pads of upcoming Launches (issue #16). One tiny read per tick says
// whether anything is due; only then does it look for pads and call a weather service.

import { type Forecast, type WeatherRequestInit } from "./forecast";
import { metNorwayForecast } from "./metno";
import { inNwsArea, nwsForecast } from "./nws";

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

interface DuePad {
  id: number;
  latitude: number;
  longitude: number;
}

/** The forecast for a place: from the Service in its area, from MET Norway anywhere else or when the Service does not cover it. */
async function forecastFor(init: WeatherRequestInit, pad: DuePad, days: number): Promise<Forecast> {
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
  const { results: pads } = await db
    .prepare(
      `SELECT p.id, p.latitude, p.longitude, MIN(l.target_time) AS soonest
       FROM launch l
       JOIN launch_poll_state s ON s.launch_id = l.id
       JOIN pad p ON p.id = l.pad_id
       LEFT JOIN pad_weather w ON w.pad_id = p.id
       WHERE s.upcoming = 1 AND l.id = (SELECT MAX(id) FROM launch WHERE source_id = l.source_id)
         AND l.target_time IS NOT NULL AND l.target_time >= ? AND l.target_time <= ?
         AND p.latitude IS NOT NULL AND p.longitude IS NOT NULL
         AND (w.pad_id IS NULL OR w.expires_at <= ?)
       GROUP BY p.id ORDER BY soonest LIMIT ?`,
    )
    .bind(from, to, from, settings.perTick)
    .all<DuePad>();

  const init: WeatherRequestInit = { fetch: deps.fetch, userAgent: settings.userAgent, now: deps.now };
  let fetched = 0;
  let failed = 0;
  for (const pad of pads) {
    try {
      const forecast = await forecastFor(init, pad, settings.days);
      await db
        .prepare(
          `INSERT INTO pad_weather (pad_id, source, source_url, retrieved_at, expires_at, series) VALUES (?, ?, ?, ?, ?, ?)
           ON CONFLICT (pad_id) DO UPDATE SET source = excluded.source, source_url = excluded.source_url,
             retrieved_at = excluded.retrieved_at, expires_at = excluded.expires_at, series = excluded.series`,
        )
        .bind(pad.id, forecast.source, forecast.sourceUrl, new Date(forecast.retrievedAt).toISOString(), new Date(forecast.expiresAt).toISOString(), JSON.stringify(forecast.points))
        .run();
      fetched++;
    } catch (err) {
      // The old forecast, if any, stays; a pad with none stays unknown, which keeps Visibility capped.
      failed++;
      log("weather-failed", { padId: pad.id, error: err instanceof Error ? err.message : "unknown" });
    }
  }

  // Try again soon after a failure or when more pads are waiting; otherwise when the first forecast expires, within the hour.
  let next = now + 60 * MINUTE;
  if (failed > 0) next = now + 15 * MINUTE;
  else if (pads.length >= settings.perTick) next = now + MINUTE;
  else {
    const soonest = await db
      .prepare("SELECT MIN(expires_at) AS e FROM pad_weather")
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
