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
  const tables = ["place_weather", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
  await poll();
});

describe("refreshing pad forecasts", () => {
  it("fetches one forecast per pad of an upcoming Launch within the window, not one per Launch, and keeps them", async () => {
    const s = services();

    const report = await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    // Pads of the fixture's Launches in the next 7 days: SLC-40, LC-39A... and Starbase; all in the US here.
    const rows = await db.prepare("SELECT place, source FROM place_weather").all<{ place: string; source: string }>();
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
    const sources = await db.prepare("SELECT DISTINCT source FROM place_weather").all<{ source: string }>();
    expect(sources.results.map((r) => r.source)).toEqual(["MET Norway"]);
    expect(s.calls.some((u) => u.includes("api.weather.gov"))).toBe(false);
  });

  it("keeps the old forecast when a fetch fails, and tries again in 15 minutes", async () => {
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const before = await db.prepare("SELECT place, retrieved_at FROM place_weather ORDER BY place").all();
    s.state.nws = "down";
    s.state.metno = "down";

    const failed = await refreshWeather({ db, fetch: s.fetch, now: () => T0 + 2 * HOUR, settings: { ...settings, perTick: 10 }, log: () => {} });

    expect(failed.failed).toBeGreaterThan(0);
    expect(failed.fetched).toBe(0);
    expect((await db.prepare("SELECT place, retrieved_at FROM place_weather ORDER BY place").all()).results).toEqual(before.results);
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

// Landing sites (#16): a booster's landing with coordinates is a place that wants a forecast too, and a landing at the pad's own
// place is the same forecast, fetched once and stored once.
describe("landing sites", () => {
  const STARSHIP = "Starship | Flight 12";
  const STARLINK = "Falcon 9 Block 5 | Starlink Group 12-1";
  const OLM_B = { latitude: 25.996603, longitude: -97.158251 }; // 0.4 km from Starbase's pad in the fixture
  const LZ1 = { latitude: 28.4858, longitude: -80.5444 }; // about 8 km from SLC-40

  const landing = (over: Record<string, unknown>) => ({ attempt: true, success: null, description: null, downrangeKm: null, location: { name: "Landing", abbrev: "L" }, type: null, latitude: null, longitude: null, ...over });
  /** Gives a Launch the boosters LL2's detailed lookup would have stored. */
  async function boosters(name: string, landings: unknown[]) {
    const id = (await db.prepare("SELECT MAX(id) AS id FROM launch WHERE name = ?").bind(name).first<number>("id"))!;
    const activity = (await db.prepare("SELECT MIN(id) AS id FROM prov_activity").first<number>("id"))!;
    await db.prepare("INSERT INTO launch_rocket_detail (launch_id, vehicle, boosters, activity_id) VALUES (?, NULL, ?, ?)")
      .bind(id, JSON.stringify(landings.map((l) => ({ type: "Core", landing: l }))), activity).run();
  }
  const apiBoosters = async (name: string) => {
    client++;
    const res = await exports.default.fetch("https://example.com/launches", { headers: { "CF-Connecting-IP": `198.51.100.${client % 250}` } });
    const body = (await res.json()) as { launches: Array<{ name: string; rocketDetail: { boosters: Array<{ landing: { weather: { skyCoverPercent: number; source: string } | null } }> } | null }> };
    return body.launches.find((l) => l.name === name)!.rocketDetail!.boosters.map((b) => b.landing.weather);
  };
  const stored = async () => (await db.prepare("SELECT place, latitude, longitude FROM place_weather ORDER BY place").all<{ place: string; latitude: number; longitude: number }>()).results;

  it("fetches a landing site of its own once, beside the pads, and serves it on the landing", async () => {
    await boosters(STARLINK, [landing({ ...LZ1, location: { name: "Landing Zone 1", abbrev: "LZ-1" } })]);
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    expect((await stored()).some((p) => Math.abs(p.latitude - LZ1.latitude) < 1e-6)).toBe(true);
    const [weather] = await apiBoosters(STARLINK);
    // The Target time is 03:15Z, so the 03:00Z hour: 3 * 4 percent.
    expect(weather).toMatchObject({ skyCoverPercent: 12, source: "National Weather Service" });
  });

  it("is the same place as the pad when it is within a kilometre: one fetch, one row, the pad's own forecast", async () => {
    const without = services();
    await refreshWeather({ db, fetch: without.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const padsOnly = (await stored()).length;
    await db.prepare("DELETE FROM place_weather").run();
    await db.prepare("DELETE FROM poll_state WHERE key = 'weather_next_due'").run();

    await boosters(STARSHIP, [landing(OLM_B)]);
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    expect((await stored()).length).toBe(padsOnly);
    expect(s.calls.filter((u) => u.includes("/points/")).length).toBe(padsOnly);
    const [weather] = await apiBoosters(STARSHIP);
    expect(weather).not.toBeNull();
    // Starship's Target time is 13:30Z: the forecast hour nearest it, as for the pad.
    expect(weather!.skyCoverPercent).toBe((await launchByName(STARSHIP)).weather!.skyCoverPercent);
  });

  it("does not store a second row when a held place's landing refreshes it, whichever of the two came first", async () => {
    await boosters(STARSHIP, [landing(OLM_B)]);
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });
    const rows = await stored();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0 + 2 * HOUR, settings: { ...settings, perTick: 10 }, log: () => {} });
    expect((await stored()).map((r) => r.place)).toEqual(rows.map((r) => r.place));
  });

  it("has none for a drone ship (no coordinates), an unplanned landing, or a landing nobody has a forecast for", async () => {
    await boosters(STARLINK, [landing({ location: { name: "Of Course I Still Love You", abbrev: "OCISLY" } }), landing({ ...LZ1, attempt: false })]);
    const s = services();
    await refreshWeather({ db, fetch: s.fetch, now: () => T0, settings: { ...settings, perTick: 10 }, log: () => {} });

    expect((await stored()).some((p) => Math.abs(p.latitude - LZ1.latitude) < 1e-6)).toBe(false); // attempt false: not wanted
    expect(await apiBoosters(STARLINK)).toEqual([null, null]);
  });
});
