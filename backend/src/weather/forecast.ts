// Sky cover forecasts for a place (issue #16). Two sources behind one shape: the National Weather
// Service in the US, MET Norway everywhere else. Both are called from the Worker with the public
// coordinates of a pad, so what they see is the Worker's address and a launch site, never a phone.

export class WeatherError extends Error {
  override name = "WeatherError";
}

/** A forecast as stored: hourly sky cover, in percent, at `epoch seconds`. */
export interface Forecast {
  source: string;
  sourceUrl: string;
  /** Epoch milliseconds. */
  retrievedAt: number;
  expiresAt: number;
  points: Array<[number, number]>;
}

export interface WeatherRequestInit {
  fetch: typeof fetch;
  /** Names us to the services, with a way to reach the owner (both ask for it). */
  userAgent: string;
  now: () => number;
}

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;

/** At most four decimals, as MET Norway's terms ask (about 11 m). */
export const truncate4 = (degrees: number): string => (Math.trunc(degrees * 10_000) / 10_000).toFixed(4);

/**
 * GETs [url] as JSON. One retry for a network error or a 5xx; anything else that is not a 200 is an
 * error, except a 404, which is returned as null so a source can say "not covered".
 */
export async function getJson(init: WeatherRequestInit, url: string, accept: string): Promise<{ body: unknown; expires: number | null } | null> {
  let last: unknown;
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const response = await init.fetch(url, { headers: { "User-Agent": init.userAgent, Accept: accept } });
      if (response.status === 404) return null;
      if (response.status >= 500) {
        last = new WeatherError(`${new URL(url).host} answered ${response.status}`);
        continue;
      }
      if (!response.ok) throw new WeatherError(`${new URL(url).host} answered ${response.status}`);
      let body: unknown;
      try {
        body = await response.json();
      } catch {
        throw new WeatherError(`${new URL(url).host} did not answer with JSON`);
      }
      const expires = Date.parse(response.headers.get("Expires") ?? "");
      return { body, expires: Number.isNaN(expires) ? null : expires };
    } catch (err) {
      if (err instanceof WeatherError) throw err;
      last = err;
    }
  }
  throw last instanceof WeatherError ? last : new WeatherError("the weather service could not be reached");
}

/** When a forecast should be fetched again: the source's Expires if it gave one, kept between 15 minutes and 6 hours. */
export function expiry(now: number, expires: number | null): number {
  return Math.min(Math.max(expires ?? now + HOUR, now + 15 * MINUTE), now + 6 * HOUR);
}

/** A percentage, or null for anything that is not one. */
export function percent(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 100 ? value : null;
}

/** Points sorted by time and trimmed to what a Launch within [days] could ask about. */
export function trim(points: Array<[number, number]>, now: number, days: number): Array<[number, number]> {
  const from = Math.floor((now - HOUR) / 1000);
  const to = Math.floor((now + (days * 24 + 6) * HOUR) / 1000);
  return points.filter(([t]) => t >= from && t <= to).sort((a, b) => a[0] - b[0]);
}

/**
 * The sky cover forecast nearest [when] (epoch milliseconds), or null if the nearest forecast hour is
 * more than 90 minutes away, which means the forecast does not reach that time.
 */
export function skyCoverAt(points: Array<[number, number]>, when: number): { percent: number; at: number } | null {
  let best: { percent: number; at: number } | null = null;
  for (const [t, p] of points) {
    const at = t * 1000;
    if (best === null || Math.abs(at - when) < Math.abs(best.at - when)) best = { percent: p, at };
  }
  return best !== null && Math.abs(best.at - when) <= 90 * MINUTE ? best : null;
}
