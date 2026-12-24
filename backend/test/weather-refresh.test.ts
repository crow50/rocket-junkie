import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import { refreshWeather, weatherSettings } from "../src/weather/refresh";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// Pad forecasts (#16): fetched for the pads of upcoming Launches, kept in D1, and answered by the read API
// as the sky cover nearest each Launch's Target time. Fake services only; no live calls.

const db = env.DB;
const HOUR = 3_600_000;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const ll2 = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key", LL2_CALLS_PER_HOUR: "60" });
const settings = weatherSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });

async function poll() {
  const fetchFake = (async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname === "/2.3.0/launches/upcoming/" ? Response.json(upcoming) : Response.json({}, { status: 404 })) as typeof fetch;
  await runTick({ db, settings: ll2, fetch: fetchFake, now: () => T0, log: () => {} });
}

/** What the fake services have been asked, and how each is made to answer. */
function services() {
  const calls: string[] = [];
  const state = { nws: "ok" as "ok" | "down", metno: "ok" as "ok" | "down" };
  // Hourly sky cover for 12 days from T0: the hour of the day times four, so a time can be checked by its hour.
  const hours = Array.from({ length: 12 * 24 }, (_, i) => T0 + i * HOUR);
  const impl = (async (input: RequestInfo | URL) => {
    const url = String(input);
    calls.push(url);
    if (url.startsWith("https://api.weather.gov/points/")) {
      return state.nws === "down" ? new Response("down", { status: 503 }) : Response.json({ properties: { forecastGridData: "https://api.weather.gov/gridpoints/MLB/57,72" } });
    }
    if (url.startsWith("https://api.weather.gov/gridpoints/")) {
      return Response.json({
        properties: { skyCover: { values: hours.map((t) => ({ validTime: `${new Date(t).toISOString().replace(".000Z", "+00:00")}/PT1H`, value: new Date(t).getUTCHours() * 4 })) } },
      });
    }
    if (url.startsWith("https://api.met.no/")) {
      return state.metno === "down"
        ? new Response("down", { status: 500 })
        : Response.json({ properties: { timeseries: hours.map((t) => ({ time: new Date(t).toISOString(), data: { instant: { details: { cloud_area_fraction: 50 } } } })) } });
    }
    return new Response("not found", { status: 404 });
  }) as typeof fetch;
  return { calls, state, fetch: impl };
}

let client = 0;
const launchByName = async (name: string) => {
  client++;
  const res = await exports.default.fetch("https://example.com/launches", { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` } });
  const body = (await res.json()) as { launches: Array<{ name: string; weather: Record<string, unknown> | null }> };
  return body.launches.find((l) => l.name === name)!;
};

beforeEach(async () => {
  const tables = ["pad_weather", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
  await poll();
});

describe("refreshing pad forecasts", () => {
  it("fetches one forecast per pad of an upcoming Launch within the window, not one per Launch, and keeps them", async () => {
    const s = services();

    const report = await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    // Pads of the fixture's Launches in the next 7 days: SLC-40, LC-39A... and Starbase; all in the US here.
    const rows = await db.prepare("SELECT pad_id, source FROM pad_weather").all<{ pad_id: number; source: string }>();
    expect(report).toMatchObject({ idle: false, failed: 0 });
    expect(rows.results.length).toBe(report.fetched);
    expect(report.fetched).toBeGreaterThanOrEqual(2);
    expect(new Set(rows.results.map((r) => r.source))).toEqual(new Set(["National Weather Service"]));
    expect(s.calls.filter((u) => u.includes("/points/")).length).toBe(report.fetched);
  });

  it("is idle until the forecasts expire, and then fetches again", async () => {
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const calls = s.calls.length;

    const soon = await refreshWeather({ db, fetch: s.fetch, now: () => T0 + 5 * 60_000, settings, log: () => {} });
    expect(soon.idle).toBe(true);
    expect(s.calls.length).toBe(calls);

    const later = await refreshWeather({ db, fetch: s.fetch, now: () => T0 + 2 * HOUR, settings: { ...settings, perTick: 10 }, log: () => {} });
    expect(later.idle).toBe(false);
    expect(later.fetched).toBeGreaterThan(0);
  });

  it("goes to MET Norway for a pad outside the Service's area, and when the Service is not there", async () => {
    await db.prepare("UPDATE pad SET latitude = 5.2391, longitude = -52.7687").run(); // Kourou
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const sources = await db.prepare("SELECT DISTINCT source FROM pad_weather").all<{ source: string }>();
    expect(sources.results.map((r) => r.source)).toEqual(["MET Norway"]);
    expect(s.calls.some((u) => u.includes("api.weather.gov"))).toBe(false);
  });

  it("keeps the old forecast when a fetch fails, and tries again in 15 minutes", async () => {
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const before = await db.prepare("SELECT pad_id, retrieved_at FROM pad_weather ORDER BY pad_id").all();
    s.state.nws = "down";
    s.state.metno = "down";

    const failed = await refreshWeather({ db, fetch: s.fetch, now: () => T0 + 2 * HOUR, settings: { ...settings, perTick: 10 }, log: () => {} });

    expect(failed.failed).toBeGreaterThan(0);
    expect(failed.fetched).toBe(0);
    expect((await db.prepare("SELECT pad_id, retrieved_at FROM pad_weather ORDER BY pad_id").all()).results).toEqual(before.results);
    const next = await db.prepare("SELECT value FROM poll_state WHERE key = 'weather_next_due'").first<string>("value");
    expect(Date.parse(next!)).toBe(T0 + 2 * HOUR + 15 * 60_000);
  });

  it("does nothing when switched off or without a contact URL", async () => {
    const s = services();
    expect((await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, enabled: false }, log: () => {} })).idle).toBe(true);
    const nameless = weatherSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "" });
    expect((await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: nameless, log: () => {} })).idle).toBe(true);
    expect(s.calls).toEqual([]);
  });
});

describe("the read API", () => {
  it("gives each Launch the sky cover forecast nearest its Target time, with where it came from", async () => {
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    // Target time 2026-12-12T03:15:00Z, Minute precision: the 03:00Z hour, 3 * 4 = 12 percent.
    const starlink = await launchByName("Falcon 9 Block 5 | Starlink Group 12-1");
    expect(starlink.weather).toMatchObject({
      skyCoverPercent: 12,
      forecastFor: "2026-12-12T03:00:00.000Z",
      source: "National Weather Service",
      credit: null,
      provenance: { class: "Asserted", agent: { kind: "source", name: "National Weather Service" }, method: "forecast", retrievedAt: "2026-12-10T12:00:00.000Z" },
    });
  });

  it("has none for a Launch with no forecast, or one whose day is not known", async () => {
    const before = await launchByName("Falcon 9 Block 5 | Starlink Group 12-1");
    expect(before.weather).toBeNull();

    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    // Day precision: the time of day is not known, so a forecast hour would claim too much.
    expect((await launchByName("Electron | Synthetic Payload A")).weather).toBeNull();
  });

  it("credits MET Norway where it is the source", async () => {
    await db.prepare("UPDATE pad SET latitude = 5.2391, longitude = -52.7687").run();
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    const launch = await launchByName("Falcon 9 Block 5 | Starlink Group 12-1");
    expect(launch.weather).toMatchObject({ skyCoverPercent: 50, source: "MET Norway", credit: "Weather data from MET Norway, CC BY 4.0" });
  });
});
