import { describe, expect, it } from "vitest";
import { skyCoverAt, truncate4, type WeatherRequestInit } from "../src/weather/forecast";
import { metNorwayForecast } from "../src/weather/metno";
import { inNwsArea, nwsForecast } from "../src/weather/nws";

// The two weather clients, with fake services (issue #16): no live calls.

const NOW = Date.parse("2026-12-10T12:00:00Z");
const HOUR = 3_600_000;
const UA = "RocketJunkie/test (https://example.org/contact)";

interface Call {
  url: string;
  userAgent: string | null;
}

/** A fetch that answers from `routes` by URL prefix, in order for repeats, and records each call. */
function fake(routes: Record<string, Array<Response | (() => Response)>>) {
  const calls: Call[] = [];
  const left = Object.fromEntries(Object.entries(routes).map(([k, v]) => [k, [...v]]));
  const impl = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    calls.push({ url, userAgent: new Headers(init?.headers).get("User-Agent") });
    const key = Object.keys(left).find((k) => url.startsWith(k));
    const next = key ? (left[key]!.length > 1 ? left[key]!.shift() : left[key]![0]) : undefined;
    if (!next) return new Response("not found", { status: 404 });
    return typeof next === "function" ? next() : next.clone();
  }) as typeof fetch;
  const init: WeatherRequestInit = { fetch: impl, userAgent: UA, now: () => NOW };
  return { init, calls };
}

const iso = (ms: number) => new Date(ms).toISOString().replace(".000Z", "+00:00");

const point = { properties: { forecastGridData: "https://api.weather.gov/gridpoints/MLB/57,72" } };
const grid = (values: unknown) => ({ properties: { skyCover: { values } } });

describe("National Weather Service", () => {
  it("reads the forecast grid for the point and spreads each interval over its hours", async () => {
    const { init, calls } = fake({
      "https://api.weather.gov/points/": [Response.json(point)],
      "https://api.weather.gov/gridpoints/": [
        Response.json(
          grid([
            { validTime: `${iso(NOW)}/PT1H`, value: 56 },
            { validTime: `${iso(NOW + HOUR)}/PT3H`, value: 80 },
            { validTime: `${iso(NOW + 4 * HOUR)}/PT1H`, value: null },
            { validTime: `${iso(NOW + 5 * HOUR)}/PT1H`, value: 120 }, // not a percentage
            { validTime: "garbage", value: 10 },
          ]),
          { headers: { Expires: new Date(NOW + 2 * HOUR).toUTCString() } },
        ),
      ],
    });

    const forecast = await nwsForecast(init, 28.56194122, -80.57735736, 7);

    expect(forecast).toMatchObject({ source: "National Weather Service", retrievedAt: NOW, expiresAt: NOW + 2 * HOUR });
    expect(forecast!.points.map(([t, p]) => [(t * 1000 - NOW) / HOUR, p])).toEqual([[0, 56], [1, 80], [2, 80], [3, 80]]);
    // The coordinates are cut to four decimals, and the Service is told who is asking.
    expect(calls[0]!.url).toBe("https://api.weather.gov/points/28.5619,-80.5773");
    expect(calls.every((c) => c.userAgent === UA)).toBe(true);
  });

  it("says null for a place it does not cover", async () => {
    const { init } = fake({ "https://api.weather.gov/points/": [new Response("{}", { status: 404 })] });
    expect(await nwsForecast(init, 51.5, -0.12, 7)).toBeNull();
  });

  it("tries again once after a 500 and then gives up", async () => {
    const ok = Response.json(point);
    const retried = fake({
      "https://api.weather.gov/points/": [new Response("down", { status: 500 }), ok],
      "https://api.weather.gov/gridpoints/": [Response.json(grid([{ validTime: `${iso(NOW)}/PT1H`, value: 10 }]))],
    });
    expect((await nwsForecast(retried.init, 28.5, -80.5, 7))!.points).toHaveLength(1);
    expect(retried.calls.filter((c) => c.url.includes("/points/"))).toHaveLength(2);

    const down = fake({ "https://api.weather.gov/points/": [new Response("down", { status: 503 })] });
    await expect(nwsForecast(down.init, 28.5, -80.5, 7)).rejects.toThrow(/503/);
    expect(down.calls).toHaveLength(2);
  });

  it("refuses an answer it cannot use: not JSON, no sky cover, or a grid on another host", async () => {
    const notJson = fake({ "https://api.weather.gov/points/": [new Response("<html>", { status: 200 })] });
    await expect(nwsForecast(notJson.init, 28.5, -80.5, 7)).rejects.toThrow(/JSON/);

    const noSky = fake({
      "https://api.weather.gov/points/": [Response.json(point)],
      "https://api.weather.gov/gridpoints/": [Response.json({ properties: {} })],
    });
    await expect(nwsForecast(noSky.init, 28.5, -80.5, 7)).rejects.toThrow(/sky cover/);

    const elsewhere = fake({
      "https://api.weather.gov/points/": [Response.json({ properties: { forecastGridData: "https://evil.example/gridpoints/x" } })],
    });
    await expect(nwsForecast(elsewhere.init, 28.5, -80.5, 7)).rejects.toThrow(/grid/);
    expect(elsewhere.calls).toHaveLength(1);
  });

  it("covers the states and territories, roughly", () => {
    expect(inNwsArea(28.56, -80.57)).toBe(true); // Florida
    expect(inNwsArea(19.4, -155.3)).toBe(true); // Hawaii
    expect(inNwsArea(5.24, -52.77)).toBe(false); // Kourou
    expect(inNwsArea(45.96, 63.31)).toBe(false); // Baikonur
  });
});

describe("MET Norway", () => {
  const series = (steps: Array<[number, unknown]>) => ({
    properties: { timeseries: steps.map(([at, cloud]) => ({ time: new Date(at).toISOString(), data: { instant: { details: { cloud_area_fraction: cloud } } } })) },
  });

  it("reads cloud_area_fraction, cuts the coordinates to four decimals and honours Expires", async () => {
    const { init, calls } = fake({
      "https://api.met.no/weatherapi/locationforecast/2.0/compact": [
        Response.json(series([[NOW, 89.8], [NOW + HOUR, 40], [NOW + 2 * HOUR, "x"]]), { headers: { Expires: new Date(NOW + 3 * HOUR).toUTCString() } }),
      ],
    });

    const forecast = await metNorwayForecast(init, 5.23917456, -52.76873, 7);

    expect(forecast).toMatchObject({ source: "MET Norway", expiresAt: NOW + 3 * HOUR });
    expect(forecast.points.map(([, p]) => p)).toEqual([89.8, 40]);
    expect(calls[0]!.url).toBe("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=5.2391&lon=-52.7687");
    expect(calls[0]!.userAgent).toBe(UA);
  });

  it("fails on a 500 twice, a body with no time series, and a series with nothing usable", async () => {
    const down = fake({ "https://api.met.no/": [new Response("down", { status: 500 })] });
    await expect(metNorwayForecast(down.init, 5, -52, 7)).rejects.toThrow(/500/);
    expect(down.calls).toHaveLength(2);

    const malformed = fake({ "https://api.met.no/": [Response.json({ nope: true })] });
    await expect(metNorwayForecast(malformed.init, 5, -52, 7)).rejects.toThrow(/time series/);

    const empty = fake({ "https://api.met.no/": [Response.json(series([[NOW, null]]))] });
    await expect(metNorwayForecast(empty.init, 5, -52, 7)).rejects.toThrow(/usable/);
  });

  it("keeps the refetch time between 15 minutes and 6 hours whatever Expires says", async () => {
    const soon = fake({ "https://api.met.no/": [Response.json(series([[NOW, 10]]), { headers: { Expires: new Date(NOW + 60_000).toUTCString() } })] });
    expect((await metNorwayForecast(soon.init, 5, -52, 7)).expiresAt).toBe(NOW + 15 * 60_000);
    const late = fake({ "https://api.met.no/": [Response.json(series([[NOW, 10]]), { headers: { Expires: new Date(NOW + 48 * HOUR).toUTCString() } })] });
    expect((await metNorwayForecast(late.init, 5, -52, 7)).expiresAt).toBe(NOW + 6 * HOUR);
  });
});

describe("the forecast at a time", () => {
  const points: Array<[number, number]> = [[NOW / 1000, 10], [NOW / 1000 + 3600, 20], [NOW / 1000 + 7200, 30]];

  it("is the forecast hour nearest the time", () => {
    expect(skyCoverAt(points, NOW + 3600_000 + 10 * 60_000)).toMatchObject({ percent: 20, at: NOW + HOUR });
    expect(skyCoverAt(points, NOW + 7200_000 + 40 * 60_000)).toMatchObject({ percent: 30 });
  });

  it("is nothing when the forecast does not reach the time", () => {
    expect(skyCoverAt(points, NOW + 4 * HOUR)).toBeNull();
    expect(skyCoverAt(points, NOW - 3 * HOUR)).toBeNull();
    expect(skyCoverAt([], NOW)).toBeNull();
  });

  it("cuts coordinates, never rounds them", () => {
    expect(truncate4(28.56199999)).toBe("28.5619");
    expect(truncate4(-80.57739)).toBe("-80.5773");
  });
});
