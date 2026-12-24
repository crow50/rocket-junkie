import { expiry, getJson, percent, trim, truncate4, WeatherError, type Forecast, type WeatherRequestInit } from "./forecast";

/**
 * Sky cover for a place from MET Norway's Locationforecast (`cloud_area_fraction`). Its terms ask for an
 * identifying User-Agent with a contact, coordinates cut to four decimals, the Expires header honoured,
 * and credit under CC BY 4.0, which the read API passes on in `credit`.
 */
export async function metNorwayForecast(init: WeatherRequestInit, latitude: number, longitude: number, days: number): Promise<Forecast> {
  const url = `https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${truncate4(latitude)}&lon=${truncate4(longitude)}`;
  const answer = await getJson(init, url, "application/json");
  if (answer === null) throw new WeatherError("api.met.no has no forecast for the place");
  const series = (answer.body as { properties?: { timeseries?: unknown } })?.properties?.timeseries;
  if (!Array.isArray(series)) throw new WeatherError("api.met.no gave no time series");
  const points: Array<[number, number]> = [];
  for (const step of series as Array<{ time?: unknown; data?: { instant?: { details?: { cloud_area_fraction?: unknown } } } }>) {
    const at = typeof step?.time === "string" ? Date.parse(step.time) : NaN;
    const p = percent(step?.data?.instant?.details?.cloud_area_fraction);
    if (!Number.isNaN(at) && p !== null) points.push([Math.floor(at / 1000), p]);
  }
  const now = init.now();
  const kept = trim(points, now, days);
  if (kept.length === 0) throw new WeatherError("api.met.no gave no usable sky cover");
  return {
    source: "MET Norway",
    sourceUrl: "https://api.met.no",
    retrievedAt: now,
    expiresAt: expiry(now, answer.expires),
    points: kept,
  };
}
