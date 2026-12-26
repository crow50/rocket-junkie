import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { parseSettings } from "../src/ll2/settings";
import { storeEvents } from "../src/events/store";
import type { Ll2Event } from "../src/events/shape";
import { runTick } from "../src/ll2/poller";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// GET /events and GET /events/:id (#28), through the Worker's fetch handler, on events stored the way the poller will.

const db = env.DB;
const RULES = (() => {
  const s = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
  return { linkTypes: s.referenceLinkTypes, socialHosts: s.socialHosts };
})();
const HOUR = 3_600_000;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;
const settings = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key", LL2_CALLS_PER_HOUR: "60" });

let client = 0;
const get = (path: string, headers: Record<string, string> = {}) => {
  client++;
  return exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}`, ...headers } });
};
const body = async (path: string) => (await (await get(path)).json()) as Record<string, any>;

const at = (ms: number) => new Date(ms).toISOString().replace(".000Z", "Z");
/** An event relative to the real clock, since the list narrows by it. */
const event = (over: Partial<Ll2Event>): Ll2Event => ({
  id: "1", name: "Event", typeId: "7", typeName: "EVA", date: at(Date.now() + 2 * HOUR), datePrecision: "Minute", durationSeconds: 3600,
  location: "ISS", description: "Spacewalk", webcastLive: false, lastUpdated: at(Date.now() - HOUR), launchIds: [], streams: [], pages: [], ...over,
});
const stream = (url: string, over: Record<string, unknown> = {}) => ({
  url, title: "Webcast", publisher: "NASA", typeId: "1", typeName: "Official Webcast", priority: 10, language: "English", live: false, startTime: null, endTime: null, ...over,
});
const store = (events: Ll2Event[], over: Record<string, unknown> = {}) =>
  storeEvents({ db, events, now: Date.now(), sourceUrl: "https://ll.thespacedevs.com/2.3.0/events/upcoming/", detailed: true, windowDays: 90, recentDays: 3, pageRules: RULES, ...over } as Parameters<typeof storeEvents>[0]);

beforeEach(async () => {
  await db.batch(["event_reference", "event_stream", "event_launch", "event", "launch_poll_state", "launch", "pad", "poll_state", "poll_call"].map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("GET /events", () => {
  it("lists the Events in date order, each with its group, TBD flags, duration, Streams and provenance", async () => {
    await store([
      event({ id: "2", name: "Later docking", typeName: "Docking", date: at(Date.now() + 30 * 24 * HOUR), datePrecision: "Day", durationSeconds: null }),
      event({ id: "1", name: "Soon EVA", streams: [stream("https://www.youtube.com/watch?v=aaaaaaaaaaa")], pages: [{ url: "https://www.nasa.gov/x", title: "Press kit", typeName: "Official Press Kit" }] }),
      event({ id: "3", name: "Briefing", typeName: "Press Event", date: at(Date.now() + 5 * HOUR) }),
    ]);

    const res = await get("/events");
    expect(res.status).toBe(200);
    const list = ((await res.json()) as { events: Array<Record<string, any>> }).events;

    expect(list.map((e) => e.name)).toEqual(["Soon EVA", "Briefing", "Later docking"]);
    expect(list.map((e) => e.group)).toEqual(["always", "press", "always"]);
    expect(list[0]).toMatchObject({
      type: { id: "7", name: "EVA" }, datePrecision: "Minute", dateTbd: false, timeTbd: false, durationSeconds: 3600, location: "ISS", description: "Spacewalk",
      webcastLive: false,
      streams: [{ playbackKind: "youtube", hidden: false, live: false, ll2Type: { name: "Official Webcast" }, provenance: { class: "Asserted", method: "vid_urls" } }],
      references: [{ title: "Press kit", typeName: "Official Press Kit", provenance: { method: "info_urls" } }],
      provenance: { class: "Asserted", agent: { kind: "source", name: "Launch Library 2", version: null }, method: "events" },
    });
    // A Day-precision Event has a day and no hour.
    expect(list[2]).toMatchObject({ dateTbd: false, timeTbd: true, durationSeconds: null });
  });

  it("leaves out an Event that ended more than a day ago, one marked outside the window, and a withdrawn Stream", async () => {
    await store([
      event({ id: "1", name: "Ended long ago", date: at(Date.now() - 60 * HOUR) }),
      event({ id: "2", name: "Ended an hour ago", date: at(Date.now() - 2 * HOUR), durationSeconds: 3600 }),
      event({ id: "3", name: "Got coarser", date: at(Date.now() + 2 * HOUR) }),
      event({ id: "4", name: "Has streams", streams: [stream("https://www.youtube.com/watch?v=bbbbbbbbbbb"), stream("https://www.youtube.com/watch?v=ccccccccccc")] }),
    ]);
    await store([event({ id: "3", name: "Got coarser", date: "2030-01-01T00:00:00Z", datePrecision: "Year" })]);
    await store([event({ id: "4", name: "Has streams", streams: [stream("https://www.youtube.com/watch?v=bbbbbbbbbbb")] })]);

    const list = ((await body("/events")).events as Array<Record<string, any>>);

    // "Ended long ago" was stored only because the test gave a recent window; the list's own cutoff drops it.
    expect(list.map((e) => e.name)).toEqual(["Ended an hour ago", "Has streams"]);
    expect(list[1]!.streams).toHaveLength(1);
  });

  it("hides a link to X and says whether the Event's webcast is live", async () => {
    await store([
      event({ webcastLive: true, streams: [stream("https://www.youtube.com/watch?v=aaaaaaaaaaa", { live: true }), stream("https://x.com/nasa/status/1", { live: true })] }),
    ]);

    const streams = (await body("/events")).events[0].streams as Array<Record<string, any>>;

    expect(streams.map((s) => [s.playbackKind, s.hidden, s.live])).toEqual([["youtube", false, true], ["open_link", true, true]]);
  });

  it("links an Event to a Launch we hold, and to none we do not", async () => {
    const fetchFake = (async () => Response.json({ ...upcoming, count: 1, results: upcoming.results.filter((r) => r.id === U(1)) })) as unknown as typeof fetch;
    await runTick({ db, settings, fetch: fetchFake, now: () => T0, log: () => {} });
    const launches = (await body("/launches")).launches as Array<{ id: string }>;
    await store([event({ id: "1", name: "Linked", launchIds: [U(1), "not-held"] }), event({ id: "2", name: "Unlinked", launchIds: ["not-held"], date: at(Date.now() + 3 * HOUR) })]);

    const list = (await body("/events")).events as Array<Record<string, any>>;

    expect(list.map((e) => [e.name, e.launchIds])).toEqual([["Linked", [launches[0]!.id]], ["Unlinked", []]]);
  });
});

describe("GET /events/:id", () => {
  it("serves one Event, including one the list no longer shows", async () => {
    await store([event({ id: "1", name: "Ended long ago", date: at(Date.now() - 60 * HOUR) })]);
    const id = (await db.prepare("SELECT id FROM event").first<number>("id"))!;

    expect((await body("/events")).events).toEqual([]);
    const one = await body(`/events/${id}`);
    expect(one.event).toMatchObject({ id: String(id), name: "Ended long ago" });
    expect(one.dataAsOf).toBeDefined();
  });

  it("is 404 for an Event that does not exist and for an id that is not in canonical form", async () => {
    expect((await get("/events/999")).status).toBe(404);
    for (const path of ["/events/0", "/events/01", "/events/-1", "/events/abc", "/events/1/2"]) expect((await get(path)).status, path).toBe(404);
  });
});

describe("caching", () => {
  it("answers 304 to the current ETag and changes it when an Event changes", async () => {
    await store([event({ id: "1" })]);
    const first = await get("/events");
    const etag = first.headers.get("ETag")!;
    expect(etag).toBeTruthy();

    expect((await get("/events", { "If-None-Match": etag })).status).toBe(304);

    await store([event({ id: "1", location: "Elsewhere" })], { now: Date.now() + 1000 });
    const second = await get("/events", { "If-None-Match": etag });
    expect(second.status).toBe(200);
    expect(second.headers.get("ETag")).not.toBe(etag);
  });

  it("refuses what the Launch routes refuse: a method other than GET and any query", async () => {
    expect((await exports.default.fetch("https://example.com/events", { method: "POST", headers: { "CF-Connecting-IP": "203.0.113.9" } })).status).toBe(405);
    expect((await get("/events?limit=5")).status).toBe(400);
  });
});
