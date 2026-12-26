import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { storeEvents } from "../src/events/store";
import { imagerySettings, refreshImagery } from "../src/imagery/refresh";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import apiDoc from "../../docs/api.md?raw";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";
import real from "./fixtures/nasa/real-items.json";

// Pictures from NASA's library (#31): found by the Worker for the Launches and Events that have a name and a day, kept as
// metadata, and read on each one's own page. The library is a fake that serves the REAL items of
// test/fixtures/nasa/real-items.json; the Launch and Event are the poller's fixtures with SYNTHETIC mission names and times.

const db = env.DB;
const DAY = 86_400_000;
const HOUR = 3_600_000;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;
const LIFTOFF = "2026-10-01T15:10:00Z";
// SYNTHETIC: ten days before liftoff, which is inside the 14-day horizon.
const NOW = Date.parse(LIFTOFF) - 10 * DAY;
const ll2 = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key", LL2_CALLS_PER_HOUR: "60" });
const settings = imagerySettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" });
const RULES = { linkTypes: ll2.referenceLinkTypes, socialHosts: ll2.socialHosts };

/** What the fake library has been asked, and how it answers. */
function library() {
  const calls: Array<{ url: string; headers: Headers }> = [];
  const state = { status: 200 };
  const impl = (async (input: RequestInfo | URL, init?: RequestInit) => {
    calls.push({ url: String(input), headers: new Headers(init?.headers) });
    return state.status === 200 ? Response.json(real) : new Response("busy", { status: state.status });
  }) as typeof fetch;
  return { calls, state, fetch: impl };
}

const rows = async (sql: string, ...binds: unknown[]) => (await db.prepare(sql).bind(...binds).all<Record<string, any>>()).results;
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<number>("version"))!;
let client = 0;
const get = (path: string) => {
  client++;
  return exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` } });
};

let launchId = 0;
beforeEach(async () => {
  const tables = ["image_match", "image_fetch", "nasa_image", "event_reference", "event_stream", "event_launch", "event", "launch_rocket_detail", "launch_poll_state", "launch_history",
    "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad", "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
  const fetchFake = (async () => Response.json(upcoming)) as unknown as typeof fetch;
  await runTick({ db, settings: ll2, fetch: fetchFake, now: () => T0, log: () => {} });
  launchId = (await db.prepare("SELECT id FROM launch WHERE source_id = ?").bind(U(1)).first<number>("id"))!;
  // SYNTHETIC: this Launch is Crew-13, at the Target time the real pictures are about.
  await db.prepare("UPDATE launch SET mission_name = 'Crew-13', target_time = ? WHERE id = ?").bind(LIFTOFF, launchId).run();
});

const refresh = (lib: ReturnType<typeof library>, now = NOW, over: Partial<typeof settings> = {}) =>
  refreshImagery({ db, fetch: lib.fetch, now: () => now, settings: { ...settings, ...over }, log: () => {} });

describe("searching the library for a Launch", () => {
  it("searches by the mission name, with no key and only a User-Agent, and keeps what passes the rule", async () => {
    const lib = library();

    const report = await refresh(lib);

    expect(report).toMatchObject({ idle: false, searches: 1, subjects: 1, failed: 0 });
    expect(lib.calls).toHaveLength(1);
    const url = new URL(lib.calls[0].url);
    expect(url.origin + url.pathname).toBe("https://images-api.nasa.gov/search");
    expect(Object.fromEntries(url.searchParams)).toEqual({ q: "Crew-13", media_type: "image", page_size: "100", year_start: "2026", year_end: "2026" });
    expect(lib.calls[0].headers.get("User-Agent")).toBe("RocketJunkie/test (https://example.org/contact)");
    expect([...lib.calls[0].headers.keys()].sort()).toEqual(["accept", "user-agent"]);
    // Of the six real items, the two NASA-credited images match. The video, the others' credits and the missing credit do not.
    expect((await rows("SELECT nasa_id FROM nasa_image ORDER BY date DESC")).map((r) => r.nasa_id)).toEqual(["KSC-20260929-PH-JLS01_0211", "KSC-20260925-PH-KLS01_0022"]);
  });

  it("serves them on the Launch's page, newest first, each credited, linked and with the rule's inputs in its Provenance", async () => {
    await refresh(library());

    const { launch } = (await (await get(`/launches/${launchId}`)).json()) as { launch: { images: Array<Record<string, any>> } };

    expect(launch.images).toHaveLength(2);
    expect(launch.images[0]).toEqual({
      id: "KSC-20260929-PH-JLS01_0211",
      title: "Crew-13 Mission Flag Raising",
      date: "2026-09-29T00:00:00.000Z",
      credit: "NASA/Jonathan Shaban",
      thumbnailUrl: "https://images-assets.nasa.gov/image/KSC-20260929-PH-JLS01_0211/KSC-20260929-PH-JLS01_0211~thumb.jpg",
      imageUrl: "https://images-assets.nasa.gov/image/KSC-20260929-PH-JLS01_0211/KSC-20260929-PH-JLS01_0211~large.jpg",
      width: 1920,
      height: 1280,
      libraryUrl: "https://images.nasa.gov/details/KSC-20260929-PH-JLS01_0211",
      provenance: {
        class: "Derived",
        agent: { kind: "rule", name: "nasa-image-match", version: "1" },
        method: "keyword+window+credit+image",
        retrievedAt: new Date(NOW).toISOString(),
        sourceUrl: "https://images-api.nasa.gov/search?q=Crew-13&media_type=image&page_size=100&year_start=2026&year_end=2026",
        inputs: {
          keyword: "Crew-13",
          name: "Crew-13",
          nameForm: "mission-name",
          windowStart: "2026-08-02T15:10:00.000Z",
          windowEnd: "2026-10-15T15:10:00.000Z",
          anchor: "2026-10-01T15:10:00.000Z",
          credit: "NASA/Jonathan Shaban",
        },
      },
    });
    expect(launch.images[1].id).toBe("KSC-20260925-PH-KLS01_0022");
  });

  it("is what docs/api.md says: its example picture is the first this run serves", async () => {
    await refresh(library());
    const example = /<!-- images-example -->\s*```json\n([\s\S]*?)\n```/.exec(apiDoc);
    expect(example).not.toBeNull();
    const { launch } = (await (await get(`/launches/${launchId}`)).json()) as { launch: { images: unknown[] } };
    expect(launch.images[0]).toEqual(JSON.parse(example![1]));
  });

  it("leaves `images` out of the list, where a page's pictures would only add weight", async () => {
    await refresh(library());
    const { launches } = (await (await get("/launches")).json()) as { launches: Array<Record<string, unknown>> };
    expect(launches.length).toBeGreaterThan(0);
    expect(launches.every((l) => !("images" in l))).toBe(true);
  });

  it("serves an empty list for a Launch with none", async () => {
    const other = (await db.prepare("SELECT id FROM launch WHERE source_id = ?").bind(U(2)).first<number>("id"))!;
    const { launch } = (await (await get(`/launches/${other}`)).json()) as { launch: { images: unknown[] } };
    expect(launch.images).toEqual([]);
  });

  it("changes nothing when the same search is made again", async () => {
    const lib = library();
    await refresh(lib);
    const before = { version: await version(), images: await rows("SELECT * FROM nasa_image ORDER BY id"), matches: await rows("SELECT * FROM image_match ORDER BY id") };
    // The 24-hour point: another search is due, and the library says the same.
    const again = await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR);

    expect(again).toMatchObject({ idle: false, searches: 1, subjects: 1 });
    expect(lib.calls).toHaveLength(2);
    expect(await version()).toBe(before.version);
    expect(await rows("SELECT * FROM nasa_image ORDER BY id")).toEqual(before.images);
    expect(await rows("SELECT * FROM image_match ORDER BY id")).toEqual(before.matches);
  });

  it("changes the read version only when what is stored changes", async () => {
    const lib = library();
    await refresh(lib);
    const v = await version();
    // The library corrects a title.
    const changed = structuredClone(real);
    changed.collection.items[0].data[0].title = "Crew-13 Mission Flag Raising (corrected)";
    const fixed = (async () => Response.json(changed)) as unknown as typeof fetch;
    await refreshImagery({ db, fetch: fixed, now: () => Date.parse(LIFTOFF) - 23 * HOUR, settings, log: () => {} });
    expect(await version()).toBeGreaterThan(v);
    expect((await rows("SELECT title FROM nasa_image WHERE nasa_id = 'KSC-20260929-PH-JLS01_0211'"))[0].title).toBe("Crew-13 Mission Flag Raising (corrected)");
  });

  it("drops a picture the Launch no longer matches, when its Target time moves out of the window", async () => {
    await refresh(library());
    await db.prepare("UPDATE launch SET target_time = '2026-12-05T00:00:00Z' WHERE id = ?").bind(launchId).run();
    // Within the horizon of the new time, and a search is due as the first of its schedule.
    await refresh(library(), Date.parse("2026-12-01T00:00:00Z"));
    expect(await rows("SELECT * FROM image_match")).toEqual([]);
    expect(await rows("SELECT * FROM nasa_image")).toEqual([]);
  });

  it("keeps what is stored when the library fails, and tries again after a longer wait each time", async () => {
    const lib = library();
    await refresh(lib);
    const stored = await rows("SELECT * FROM image_match ORDER BY id");
    const v = await version();
    lib.state.status = 503;

    const failed = await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR);

    expect(failed).toMatchObject({ failed: 1, subjects: 0 });
    expect(await rows("SELECT * FROM image_match ORDER BY id")).toEqual(stored);
    expect(await version()).toBe(v);
    const callsAfterFail = lib.calls.length;
    // Backed off: nothing for 15 minutes, then a try, and then 30.
    expect((await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR + 10 * 60_000)).idle).toBe(true);
    expect(lib.calls).toHaveLength(callsAfterFail);
    expect((await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR + 16 * 60_000)).failed).toBe(1);
    expect((await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR + 16 * 60_000 + 20 * 60_000)).idle).toBe(true);
    // And it recovers: the stored pictures are unchanged, the search is marked done, and the wait is forgotten.
    lib.state.status = 200;
    const ok = await refresh(lib, Date.parse(LIFTOFF) - 23 * HOUR + 16 * 60_000 + 31 * 60_000);
    expect(ok).toMatchObject({ failed: 0, subjects: 1 });
    expect(await rows("SELECT * FROM image_match ORDER BY id")).toEqual(stored);
  });

  it("holds to the cap on a day's requests, and goes on the next day", async () => {
    // SYNTHETIC: a name with three forms, so one search of it costs three requests.
    await db.prepare("UPDATE launch SET mission_name = 'Crew-13 (Dragon Endeavour)' WHERE id = ?").bind(launchId).run();
    const lib = library();

    const first = await refresh(lib, NOW, { dailyRequests: 4 });
    expect(first).toMatchObject({ searches: 3, subjects: 1 });
    // Made due again the same day (as a moved Target time would), a second search would need three more: 3 + 3 is over 4.
    await db.prepare("DELETE FROM image_fetch").run();
    await db.prepare("DELETE FROM poll_state WHERE key = 'nasa_next_due'").run();
    const again = await refresh(lib, NOW + 2 * HOUR, { dailyRequests: 4 });
    expect(again.searches).toBe(0);
    expect(lib.calls).toHaveLength(3);
    // It waits for the next UTC day, and then searches.
    expect((await refresh(lib, NOW + 3 * HOUR, { dailyRequests: 4 })).idle).toBe(true);
    const nextDay = await refresh(lib, NOW + 1 * DAY, { dailyRequests: 4 });
    expect(nextDay).toMatchObject({ searches: 3, subjects: 1 });
    expect(lib.calls).toHaveLength(6);
  });

  it("is idle until something is due, and when it is turned off", async () => {
    const lib = library();
    await refresh(lib);
    expect((await refresh(lib, NOW + 5 * 60_000)).idle).toBe(true);
    expect((await refresh(library(), NOW, { enabled: false })).idle).toBe(true);
    expect((await refresh(library(), NOW, { userAgent: "RocketJunkie/test ()" })).idle).toBe(true);
    expect(lib.calls).toHaveLength(1);
  });

  it("does not search a Launch that is more than 14 days away, one with no mission name, or one with a Date TBD", async () => {
    const lib = library();
    expect((await refresh(lib, Date.parse(LIFTOFF) - 20 * DAY)).searches).toBe(0);
    await db.prepare("UPDATE launch SET mission_name = NULL WHERE id = ?").bind(launchId).run();
    expect((await refresh(lib, NOW, { perTick: 5 })).searches).toBe(0);
    await db.prepare("UPDATE launch SET mission_name = 'Crew-13', target_time_precision = 'Year' WHERE id = ?").bind(launchId).run();
    expect((await refresh(lib, NOW, { perTick: 5 })).searches).toBe(0);
    expect(lib.calls).toHaveLength(0);
  });
});

describe("searching the library for an Event", () => {
  // SYNTHETIC Events; the pictures are the same real items.
  const at = (iso: string) => iso;
  async function addEvent(name: string, date: string, about: string[] = []) {
    const events = [{
      id: `ev-${name}`, name, typeId: "7", typeName: "EVA", date: at(date), datePrecision: "Minute", durationSeconds: 3600, location: "ISS", description: null,
      webcastLive: false, lastUpdated: null, launchIds: about, streams: [], pages: [],
    }];
    await storeEvents({ db, events, now: NOW, sourceUrl: "https://ll.thespacedevs.com/2.3.0/events/upcoming/", detailed: true, windowDays: 400, recentDays: 3, pageRules: RULES });
    return (await db.prepare("SELECT id FROM event WHERE name = ?").bind(name).first<number>("id"))!;
  }

  it("matches by the Event's own name", async () => {
    const id = await addEvent("Crew-13", "2026-10-03T12:00:00Z");
    // The Launch is out of the way, so only the Event is looked for.
    await db.prepare("UPDATE launch SET mission_name = NULL WHERE id = ?").bind(launchId).run();

    const report = await refresh(library());

    expect(report).toMatchObject({ subjects: 1 });
    const { event } = (await (await get(`/events/${id}`)).json()) as { event: { images: Array<Record<string, any>> } };
    expect(event.images.map((i) => i.id)).toEqual(["KSC-20260929-PH-JLS01_0211", "KSC-20260925-PH-KLS01_0022"]);
    expect(event.images[0].provenance.inputs).toMatchObject({ keyword: "Crew-13", nameForm: "event-name", anchor: "2026-10-03T12:00:00.000Z" });
  });

  it("matches by the mission name of a Launch the Event is about", async () => {
    // LL2 says this Event is about the Launch we hold as Crew-13.
    const id = await addEvent("Dragon arrives at the Station", "2026-10-03T12:00:00Z", [U(1)]);
    await db.prepare("UPDATE launch SET mission_name = NULL WHERE id = ?").bind(launchId).run();
    await db.prepare("UPDATE launch SET mission_name = 'Crew-13' WHERE source_id = ?").bind(U(1)).run();
    expect((await rows("SELECT * FROM event_launch")).length).toBe(1);

    await refresh(library(), NOW, { perTick: 5 });

    const { event } = (await (await get(`/events/${id}`)).json()) as { event: { images: Array<Record<string, any>> } };
    expect(event.images.map((i) => i.id)).toEqual(["KSC-20260929-PH-JLS01_0211", "KSC-20260925-PH-KLS01_0022"]);
    expect(event.images[0].provenance.inputs.nameForm).toBe("related-mission-name");
  });

  it("leaves `images` out of the Event list", async () => {
    const now = Date.now();
    const events = [{
      id: "list-1", name: "Crew-13", typeId: "7", typeName: "EVA", date: new Date(now + 2 * HOUR).toISOString(), datePrecision: "Minute", durationSeconds: 3600,
      location: "ISS", description: null, webcastLive: false, lastUpdated: null, launchIds: [], streams: [], pages: [],
    }];
    await storeEvents({ db, events, now, sourceUrl: "https://ll.thespacedevs.com/2.3.0/events/upcoming/", detailed: true, windowDays: 90, recentDays: 3, pageRules: RULES });
    const id = (await db.prepare("SELECT id FROM event WHERE name = 'Crew-13'").first<number>("id"))!;
    // A stored match, put there directly: the lists never carry it whatever is stored.
    await db.prepare("INSERT INTO nasa_image (nasa_id, title, date, photographer, thumbnail_url, image_url, library_url, retrieved_at) VALUES ('x', 't', '2026-12-01T00:00:00Z', 'NASA/x', 'https://images-assets.nasa.gov/a~thumb.jpg', 'https://images-assets.nasa.gov/a~large.jpg', 'https://images.nasa.gov/details/x', '2026-12-01T00:00:00Z')").run();
    await db.prepare("INSERT INTO image_match (subject_type, subject_id, image_id, rule_version, keyword, name, name_form, window_start, window_end, anchor, credit, retrieved_at, source_url) SELECT 'event', ?, id, '1', 'k', 'n', 'event-name', 'a', 'b', 'c', 'NASA/x', 'r', 's' FROM nasa_image").bind(id).run();

    const list = ((await (await get("/events")).json()) as { events: Array<Record<string, unknown>> }).events;
    expect(list.length).toBe(1);
    expect("images" in list[0]).toBe(false);
    expect(((await (await get(`/events/${id}`)).json()) as { event: { images: unknown[] } }).event.images).toHaveLength(1);
  });
});
