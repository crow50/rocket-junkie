import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { eventGroup, isKnownEventType } from "../src/events/groups";
import { durationSeconds, validateEvent, type Ll2Event } from "../src/events/shape";
import { parseSettings } from "../src/ll2/settings";
import { storeEvents, type StoreEventsReport } from "../src/events/store";
import upcoming from "./fixtures/ll2/captured/events/events-upcoming-detailed.json";
import previous from "./fixtures/ll2/captured/events/events-previous-normal.json";

// Events (#28, ADR-0011): reading LL2's event shape, the listing groups, and keeping them in their own tables.
// REAL captures of 2026-12-21 (events/upcoming at detailed level, events/previous at normal level) plus a few
// SYNTHETIC events, labelled, for what the captures do not hold.

const db = env.DB;
const RULES = (() => {
  const s = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
  return { linkTypes: s.referenceLinkTypes, socialHosts: s.socialHosts };
})();
const NOW = Date.parse("2026-12-21T12:00:00Z");
const read = (raw: unknown[]) => raw.map((e) => validateEvent(e)).filter((e): e is Ll2Event => e !== null);
const realUpcoming = read(upcoming.results);
const realPrevious = read(previous.results);

const store = (events: Ll2Event[], over: Partial<Parameters<typeof storeEvents>[0]> = {}): Promise<StoreEventsReport> =>
  storeEvents({ db, events, now: NOW, sourceUrl: "https://ll.thespacedevs.com/2.3.0/events/upcoming/", detailed: true, windowDays: 90, recentDays: 3, pageRules: RULES, ...over });
const rows = async (sql: string, ...binds: unknown[]) => (await db.prepare(sql).bind(...binds).all<Record<string, unknown>>()).results;
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<number>("version"))!;

/** A SYNTHETIC event for what the captures do not hold. */
const synthetic = (over: Partial<Ll2Event> = {}): Ll2Event => ({
  id: "9001", name: "Synthetic Splashdown", typeId: "99", typeName: "Splashdown", date: "2026-12-22T18:00:00Z", datePrecision: "Minute",
  durationSeconds: 3600, location: "Pacific Ocean", description: null, webcastLive: false, lastUpdated: "2026-12-21T10:00:00Z",
  launchIds: null, streams: null, pages: null, ...over,
});

beforeEach(async () => {
  await db.batch(["event_reference", "event_stream", "event_launch", "event"].map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("reading LL2's events", () => {
  it("reads every event of both real captures", () => {
    expect(realUpcoming).toHaveLength(25);
    expect(realPrevious).toHaveLength(18);
  });

  it("reads a real event's fields, Streams and Launch link", () => {
    const relocation = realUpcoming.find((e) => e.id === "1582")!;
    expect(relocation).toMatchObject({
      name: "Crew-13 Crew Dragon Relocation", typeName: "Spacecraft Relocation", datePrecision: "Minute", date: "2026-12-21T11:20:00Z",
      durationSeconds: 1 * 3600 + 23 * 60 + 15, webcastLive: false,
    });
    expect(relocation.launchIds).toHaveLength(1);
    expect(relocation.streams!.map((s) => [s.url.split("/")[2], s.typeName])).toEqual([["www.youtube.com", "Official Webcast"], ["plus.nasa.gov", "Official Webcast"]]);
    expect(relocation.pages!.length).toBeGreaterThan(0);
  });

  it("says nothing about Launch links in a normal-level response, which does not carry them", () => {
    expect(realPrevious.every((e) => e.launchIds === null)).toBe(true);
    expect(realUpcoming.every((e) => e.launchIds !== null)).toBe(true);
  });

  it("reads ISO 8601 durations and refuses what is not one", () => {
    expect(durationSeconds("PT1H23M15S")).toBe(4995);
    expect(durationSeconds("PT9H9M10S")).toBe(32950);
    expect(durationSeconds("P1DT2H")).toBe(93600);
    expect(durationSeconds("PT48M13S")).toBe(2893);
    for (const bad of [null, undefined, "", "P", "PT", "1:23", "PT-5M", 5]) expect(durationSeconds(bad), String(bad)).toBeNull();
  });

  it("drops an event it cannot trust without hiding the rest", () => {
    expect(validateEvent({ id: 1 })).toBeNull();
    expect(validateEvent({ id: 1, name: "X", date: "not a time" })).toBeNull();
    expect(validateEvent({ id: 1, name: "X", date: null, date_precision: "Day" })).toBeNull();
    expect(validateEvent(null)).toBeNull();
    expect(read([{ id: 1 }, upcoming.results[0]])).toHaveLength(1);
  });
});

describe("the listing groups", () => {
  it("sorts every type in the real captures as the issue says", () => {
    const types = new Set([...realUpcoming, ...realPrevious].map((e) => e.typeName!));
    const grouped = Object.fromEntries([...types].map((t) => [t, eventGroup(t)]));
    expect(grouped).toEqual({
      "Spacecraft Relocation": "always", "Press Event": "press", Flyby: "with-stream", Docking: "always", "Spacecraft Undocking": "always",
      "Spacecraft Landing": "always", "Spacecraft Berthing": "always", "Spacecraft Release": "always", "Spacecraft Event": "with-stream",
      "Orbital Insertion": "with-stream", Rollout: "with-stream", "Spacecraft Capture": "always", EVA: "always", "Static Fire": "with-stream",
      "Change of Command": "with-stream",
    });
    expect([...types].every(isKnownEventType)).toBe(true);
  });

  it("treats a Splashdown as always and a type it has not seen as with-stream", () => {
    expect(eventGroup("Splashdown")).toBe("always");
    expect(eventGroup("Lunar Eclipse")).toBe("with-stream");
    expect(eventGroup(null)).toBe("with-stream");
    expect(isKnownEventType("Lunar Eclipse")).toBe(false);
  });
});

describe("keeping events", () => {
  it("keeps Month-or-finer dates inside the window and never a Quarter, Half or Year placeholder", async () => {
    const report = await store(realUpcoming);

    // Real: Quarter 1 (2: Undocking, Landing) and Year (4: Berthing, Release, Landing, Spacecraft Event) placeholders.
    expect(report.notKeptCoarse).toBe(6);
    expect(report.notKeptUnrecognised).toBe(0);
    const names = (await rows("SELECT source_id, date_precision FROM event ORDER BY date")).map((r) => `${r.source_id}:${r.date_precision}`);
    expect(names).toEqual(["1582:Minute", "1583:Minute", "384:Day", "365:Month"]);
    // The others are Day or Month events years off: outside the 90 day window, so not stored.
    expect(report.inserted).toBe(4);
    expect(report.outsideWindow).toBe(15);
  });

  it("counts an unrecognised precision and a missing date as not kept", async () => {
    const report = await store([
      synthetic({ id: "9002", datePrecision: "Sometime Soon" }),
      synthetic({ id: "9003", date: null, datePrecision: null }),
      synthetic({ id: "9004", datePrecision: null }),
    ]);
    expect(report).toMatchObject({ inserted: 0, notKeptUnrecognised: 3 });
    expect(await rows("SELECT id FROM event")).toEqual([]);
  });

  it("counts a type the table does not know", async () => {
    const report = await store([synthetic({ typeName: "Lunar Eclipse" }), synthetic({ id: "9002" })]);
    expect(report.unseenTypes).toBe(1);
    expect(report.inserted).toBe(2); // still stored
  });

  it("keeps a recent event inside the days it stays listed, and not one older than that", async () => {
    const report = await store(realPrevious);
    // Only the 21 December ones are within 3 days of the clock.
    expect((await rows("SELECT source_id FROM event ORDER BY source_id")).map((r) => r.source_id)).toEqual(["1582", "1583"]);
    expect(report.inserted).toBe(2);
  });

  it("marks a held event whose date became coarser or left the window, and does not delete it", async () => {
    await store([synthetic()]);
    expect((await rows("SELECT in_window FROM event"))[0]!.in_window).toBe(1);

    await store([synthetic({ date: "2027-12-31T00:00:00Z", datePrecision: "Year" })]);
    expect(await rows("SELECT source_id, in_window FROM event")).toEqual([{ source_id: "9001", in_window: 0 }]);

    await store([synthetic({ date: "2030-01-01T00:00:00Z", datePrecision: "Day" })]);
    expect((await rows("SELECT in_window FROM event"))[0]!.in_window).toBe(0);
  });

  it("records where each came from, and that it is Launch Library 2's", async () => {
    await store([synthetic()]);
    expect(await rows("SELECT method, retrieved_at, source_url FROM event")).toEqual([
      { method: "events", retrieved_at: "2026-12-21T12:00:00.000Z", source_url: "https://ll.thespacedevs.com/2.3.0/events/upcoming/" },
    ]);
  });
});

describe("replaying a response", () => {
  it("writes nothing the second time and leaves the read version alone", async () => {
    await store(realUpcoming);
    const before = await version();
    const events = await rows("SELECT * FROM event ORDER BY id");
    const streams = await rows("SELECT * FROM event_stream ORDER BY id");

    const report = await store(realUpcoming, { now: NOW + 600_000 });

    expect(report).toMatchObject({ inserted: 0, updated: 0, unchanged: 4 });
    expect(await version()).toBe(before);
    expect(await rows("SELECT * FROM event ORDER BY id")).toEqual(events); // retrieved_at did not move either
    expect(await rows("SELECT * FROM event_stream ORDER BY id")).toEqual(streams);
  });

  it("updates an event whose facts changed, and moves its retrieval time with them", async () => {
    await store([synthetic()]);
    const report = await store([synthetic({ date: "2026-12-22T19:00:00Z" })], { now: NOW + 3_600_000 });

    expect(report.updated).toBe(1);
    expect(await rows("SELECT date, retrieved_at FROM event")).toEqual([{ date: "2026-12-22T19:00:00Z", retrieved_at: "2026-12-21T13:00:00.000Z" }]);
  });
});

describe("pages to read (#29)", () => {
  const page = (url: string, typeName: string | null) => ({ url, title: "A page", typeName });

  it("lists https pages of an allowed type, including Official Press Kit, and counts the rest", async () => {
    const report = await store([
      synthetic({
        pages: [
          page("https://www.nasa.gov/kit", "Official Press Kit"), // allowed for Events
          page("https://www.nasa.gov/page", "Official Page"), // allowed for Launches too
          page("http://www.nasa.gov/plain", "Official Page"), // not https
          page("https://x.com/nasa/status/1", "Official Page"), // social
          page("https://www.facebook.com/nasa", "Official Page"), // social, by host
          page("https://www.nasa.gov/untyped", null), // no type
          page("https://www.nasa.gov/other", "News Article"), // a type not on the list
        ],
      }),
    ]);

    expect(report).toMatchObject({ pagesNotHttps: 1, pagesSocial: 2, pagesUntyped: 1, pagesUnlistedType: 1 });
    expect((await rows("SELECT url, type_name FROM event_reference ORDER BY id")).map((r) => [r.url, r.type_name])).toEqual([
      ["https://www.nasa.gov/kit", "Official Press Kit"],
      ["https://www.nasa.gov/page", "Official Page"],
    ]);
  });

  it("matches a social host's subdomains, and a type the owner adds to the setting is allowed", async () => {
    const wider = { linkTypes: [...RULES.linkTypes, "News Article"], socialHosts: RULES.socialHosts };
    const report = await store(
      [synthetic({ pages: [page("https://m.youtube.com/x", "Official Page"), page("https://www.nasa.gov/other", "News Article")] })],
      { pageRules: wider },
    );
    expect(report).toMatchObject({ pagesSocial: 1, pagesUnlistedType: 0 });
    expect((await rows("SELECT url FROM event_reference")).map((r) => r.url)).toEqual(["https://www.nasa.gov/other"]);
  });

  it("withdraws a page that a detailed response lists no more, and one that no longer passes the rules counts as unlisted", async () => {
    await store([synthetic({ pages: [page("https://www.nasa.gov/kit", "Official Press Kit")] })]);
    await store([synthetic({ pages: [page("https://www.nasa.gov/kit", null)] })], { now: NOW + 60_000 });
    expect((await rows("SELECT withdrawn_at FROM event_reference")).map((r) => r.withdrawn_at)).toEqual(["2026-12-21T12:01:00.000Z"]);
  });
});

describe("Streams and Launch links", () => {
  const relocation = () => structuredClone(realUpcoming.find((e) => e.id === "1582")!);

  it("stores a real event's Streams, one per URL, and its Launch link", async () => {
    await store([relocation()]);
    expect((await rows("SELECT url, type_name, hidden_reason, withdrawn_at FROM event_stream ORDER BY id")).map((r) => [String(r.url).split("/")[2], r.type_name, r.hidden_reason, r.withdrawn_at]))
      .toEqual([["www.youtube.com", "Official Webcast", null, null], ["plus.nasa.gov", "Official Webcast", null, null]]);
    expect(await rows("SELECT launch_source_id FROM event_launch")).toHaveLength(1);
  });

  it("hides a link to X by default, as for Launches", async () => {
    const e = relocation();
    e.streams = [{ ...e.streams![0]!, url: "https://x.com/nasa/status/1" }];
    await store([e]);
    expect((await rows("SELECT hidden_reason FROM event_stream"))[0]!.hidden_reason).toMatch(/X/);
  });

  it("withdraws a Stream a detailed response no longer lists, and never on a normal-level one", async () => {
    await store([relocation()]);
    const fewer = relocation();
    fewer.streams = [fewer.streams![0]!];

    await store([fewer], { detailed: false });
    expect((await rows("SELECT withdrawn_at FROM event_stream")).map((r) => r.withdrawn_at)).toEqual([null, null]);

    await store([fewer], { detailed: true, now: NOW + 60_000 });
    expect((await rows("SELECT withdrawn_at FROM event_stream ORDER BY id")).map((r) => r.withdrawn_at)).toEqual([null, "2026-12-21T12:01:00.000Z"]);

    // It comes back when LL2 lists it again.
    await store([relocation()], { now: NOW + 120_000 });
    expect((await rows("SELECT withdrawn_at FROM event_stream")).map((r) => r.withdrawn_at)).toEqual([null, null]);
  });

  it("withdraws nothing from a response that carries no list at all", async () => {
    await store([relocation()]);
    const bare = relocation();
    bare.streams = null;
    bare.pages = null;
    await store([bare], { detailed: true, now: NOW + 60_000 });
    expect((await rows("SELECT withdrawn_at FROM event_stream")).every((r) => r.withdrawn_at === null)).toBe(true);
    expect((await rows("SELECT withdrawn_at FROM event_reference")).every((r) => r.withdrawn_at === null)).toBe(true);
  });

  it("links an event to a Launch only when LL2 says so, and a normal-level response does not unlink", async () => {
    await store([synthetic({ launchIds: [] })]);
    expect(await rows("SELECT * FROM event_launch")).toEqual([]);

    await store([synthetic({ launchIds: ["abc"] })], { now: NOW + 60_000 });
    expect((await rows("SELECT launch_source_id FROM event_launch")).map((r) => r.launch_source_id)).toEqual(["abc"]);

    await store([synthetic({ launchIds: null })], { detailed: false, now: NOW + 120_000 });
    expect(await rows("SELECT * FROM event_launch")).toHaveLength(1);

    await store([synthetic({ launchIds: [] })], { now: NOW + 180_000 });
    expect(await rows("SELECT * FROM event_launch")).toEqual([]);
  });
});

describe("changes worth telling phones of (#116)", () => {
  it("finds a moved date and a webcast going live in an Event already held, and nothing for a new one or a replay", async () => {
    const first = await store([synthetic()]);
    expect(first.changes).toEqual([]); // new: not news

    const moved = await store([synthetic({ date: "2026-12-22T21:00:00Z", webcastLive: true })], { now: NOW + 60_000 });
    const id = (await rows("SELECT id FROM event"))[0]!.id as number;
    expect(moved.changes).toEqual([
      { event: { id, name: "Synthetic Splashdown", typeName: "Splashdown", date: "2026-12-22T21:00:00Z", datePrecision: "Minute" }, kinds: ["date", "stream-live"] },
    ]);

    const replay = await store([synthetic({ date: "2026-12-22T21:00:00Z", webcastLive: true })], { now: NOW + 120_000 });
    expect(replay.changes).toEqual([]);

    const ended = await store([synthetic({ date: "2026-12-22T21:00:00Z", webcastLive: false })], { now: NOW + 180_000 });
    expect(ended.changes.map((c) => c.kinds)).toEqual([["stream-ended"]]);
  });

  it("finds nothing in a change that is not about the date or the webcast, or in a placeholder date shifting", async () => {
    await store([synthetic({ datePrecision: "Day" })]);
    const renamed = await store([synthetic({ datePrecision: "Day", name: "Renamed", date: "2026-12-23T00:00:00Z" })], { now: NOW + 60_000 });
    expect(renamed.changes).toEqual([]);
    expect(renamed.updated).toBe(1);
  });

  it("finds nothing for an Event that leaves the window", async () => {
    await store([synthetic()]);
    const gone = await store([synthetic({ date: "2030-01-01T00:00:00Z" })], { now: NOW + 60_000 });
    expect(gone.changes).toEqual([]);
  });
});
