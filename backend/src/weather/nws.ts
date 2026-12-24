import { expiry, getJson, percent, trim, truncate4, WeatherError, type Forecast, type WeatherRequestInit } from "./forecast";

const HOST = "https://api.weather.gov";

/** Where the National Weather Service forecasts, roughly: the states and territories. A 404 from it still means "not covered". */
export const inNwsArea = (latitude: number, longitude: number): boolean =>
  latitude >= 17 && latitude <= 72 && longitude >= -180 && longitude <= -64;

const DURATION = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?)?$/;

/** The hourly times an NWS interval, "2026-12-24T16:00:00+00:00/PT3H", covers; empty for one that is not readable. */
function hoursOf(validTime: unknown): number[] {
  if (typeof validTime !== "string") return [];
  const [start, duration] = validTime.split("/");
  const from = Date.parse(start ?? "");
  const match = DURATION.exec(duration ?? "");
  if (Number.isNaN(from) || !match) return [];
  const hours = Math.min(Number(match[1] ?? 0) * 24 + Number(match[2] ?? 0) || 1, 48);
  return Array.from({ length: hours }, (_, i) => from + i * 3_600_000);
}

/**
 * Sky cover for a place from api.weather.gov: the point gives its forecast grid, and the grid gives
 * `skyCover` in percent over time. Returns null for a place the Service does not cover.
 */
export async function nwsForecast(init: WeatherRequestInit, latitude: number, longitude: number, days: number): Promise<Forecast | null> {
  const accept = "application/geo+json";
  const point = await getJson(init, `${HOST}/points/${truncate4(latitude)},${truncate4(longitude)}`, accept);
  if (point === null) return null;
  const gridUrl = (point.body as { properties?: { forecastGridData?: unknown } })?.properties?.forecastGridData;
  // Only follows a link that stays on the Service's own host.
  if (typeof gridUrl !== "string" || !gridUrl.startsWith(`${HOST}/gridpoints/`)) throw new WeatherError("api.weather.gov gave no forecast grid");
  const grid = await getJson(init, gridUrl, accept);
  if (grid === null) throw new WeatherError("api.weather.gov has no grid for the point it gave");
  const values = (grid.body as { properties?: { skyCover?: { values?: unknown } } })?.properties?.skyCover?.values;
  if (!Array.isArray(values)) throw new WeatherError("api.weather.gov gave no sky cover");
  const points: Array<[number, number]> = [];
  for (const entry of values as Array<{ validTime?: unknown; value?: unknown }>) {
    const p = percent(entry?.value);
    if (p === null) continue;
    for (const at of hoursOf(entry?.validTime)) points.push([Math.floor(at / 1000), p]);
  }
  const now = init.now();
  const kept = trim(points, now, days);
  if (kept.length === 0) throw new WeatherError("api.weather.gov gave no usable sky cover");
  return {
    source: "National Weather Service",
    sourceUrl: "https://www.weather.gov",
    retrievedAt: now,
    expiresAt: expiry(now, grid.expires),
    points: kept,
  };
}
