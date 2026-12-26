import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { attach, liveLaunchForSource, recordAssertion, recordDerivation, recordUnverified } from "../src/domain";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import lookupEnded from "./fixtures/ll2/synthetic/lookup-ended.json";
import sweepPage1 from "./fixtures/ll2/synthetic/sweep-page-1.json";
import sweepPage2 from "./fixtures/ll2/synthetic/sweep-page-2.json";
import upcomingChanged from "./fixtures/ll2/synthetic/upcoming-normal-changed.json";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// The read API (#5), observed only through the Worker's fetch handler. Data gets in the way it
// does in production: the poller ingests recorded LL2 fixtures (no live calls), and anything the
// poller does not ingest yet (Streams, References) is written through the domain module.

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const settings = parseSettings({
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_API_KEY: "test-key",
  // Room for lookups even at the hot cadence; the budget itself is the poller's concern (#4).
  LL2_CALLS_PER_HOUR: "60",
});

const HOUR = 3_600_000;
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

/**
 * Run one poller tick at `now` against a fake LL2. `page` answers every upcoming request, or is a
 * function that answers any request by its URL.
 */
async function poll(page: unknown, now = T0) {
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    const answer = typeof page === "function" ? page(url) : url.pathname === "/2.3.0/launches/upcoming/" ? page : undefined;
    if (answer === undefined) return Response.json({ detail: "Not found" }, { status: 404 });
    return answer instanceof Response ? answer.clone() : Response.json(answer);
  }) as typeof fetch;
  return runTick({ db, settings, fetch: fetchFake, now: () => now, log: () => {} });
}

// Each request gets its own client IP (RFC 5737 range) so the per-client rate limit never trips.
let client = 0;
function get(path: string, headers: Record<string, string> = {}) {
  client++;
  return exports.default.fetch(`https://example.com${path}`, {
    headers: { "CF-Connecting-IP": `203.0.113.${client % 250}`, ...headers },
  });
}

// D1 storage is shared by the tests in a file, so each test starts from empty tables.
beforeEach(async () => {
  const tables = ["launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("GET /launches", () => {
  it("lists the upcoming Launches from the last poll in Target time order", async () => {
    await poll(upcoming);

    const res = await get("/launches");
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toContain("application/json");
    const body = (await res.json()) as { launches: Record<string, unknown>[] };

    // Launches 1 to 10 of the fixture; 20 to 23 are too coarse to keep and 30 is malformed.
    expect(body.launches.map((l) => l.name)).toEqual([
      "Falcon 9 Block 5 | Synthetic Deployed",
      "Electron | Synthetic Partial",
      "Vulcan VC4S | Synthetic Failure",
      "Falcon 9 Block 5 | Synthetic Success",
      "Falcon 9 Block 5 | Synthetic In Flight",
      "Falcon 9 Block 5 | Starlink Group 12-1",
      "Starship | Flight 12",
      "Electron | Synthetic Payload A",
      "Falcon 9 Block 5 | Synthetic Unknown Status",
      "Falcon Heavy | Synthetic TBC",
    ]);
    expect(body.launches[5]).toMatchObject({
      id: expect.any(String),
      name: "Falcon 9 Block 5 | Starlink Group 12-1",
      status: "Go for Launch",
      statusAbbrev: "Go",
      targetTime: "2026-12-12T03:15:00Z",
      targetTimePrecision: "Minute",
      windowStart: "2026-12-12T03:15:00Z",
      windowEnd: "2026-12-12T07:45:00Z",
      rocket: "Falcon 9 Block 5",
      agency: "SpaceX",
      mission: "Starlink Group 12-1",
      missionDescription: "A batch of satellites for the Starlink mega-constellation.",
      pad: { name: "Space Launch Complex 40", latitude: 28.56194122, longitude: -80.57735736 },
    });
  });

  it("gives every Launch its state and the instant it becomes overdue (#47)", async () => {
    await poll(upcoming);

    const body = (await (await get("/launches")).json()) as { launches: Array<{ name: string; status: string; state: string; overdueAfter: string | null; windowEnd: string | null }> };

    const states = Object.fromEntries(body.launches.map((l) => [l.name, l.state]));
    expect(states["Falcon 9 Block 5 | Starlink Group 12-1"]).toBe("go");
    expect(states["Falcon 9 Block 5 | Synthetic Success"]).toBe("success");
    expect(states["Vulcan VC4S | Synthetic Failure"]).toBe("failure");
    expect(states["Falcon 9 Block 5 | Synthetic In Flight"]).toBe("in-flight");
    // A status LL2 gives that we have not seen is unknown, and its name is served as given.
    const unseen = body.launches.find((l) => l.name === "Falcon 9 Block 5 | Synthetic Unknown Status")!;
    expect(unseen.state).toBe("unknown");
    expect(unseen.status).not.toBe("");
    // Every Launch carries both, and an outcome never becomes overdue.
    expect(body.launches.every((l) => typeof l.state === "string" && "overdueAfter" in l)).toBe(true);
    expect(body.launches.filter((l) => ["success", "failure", "in-flight"].includes(l.state)).every((l) => l.overdueAfter === null)).toBe(true);
    const go = body.launches.find((l) => l.name === "Falcon 9 Block 5 | Starlink Group 12-1")!;
    expect(go.overdueAfter).toBe(new Date(go.windowEnd!).toISOString());
  });

  it("reports dataAsOf as the start of the last successful poll", async () => {
    await poll(upcoming, T0); // the first tick is a sweep
    expect(((await (await get("/launches")).json()) as { dataAsOf: unknown }).dataAsOf).toBe("2026-12-10T12:00:00.000Z");

    await poll(upcoming, T0 + HOUR); // an incremental poll
    expect(((await (await get("/launches")).json()) as { dataAsOf: unknown }).dataAsOf).toBe("2026-12-10T13:00:00.000Z");

    // A failed poll leaves it where it was, so clients can tell the data is getting stale.
    const report = await poll(new Response("unavailable", { status: 503 }), T0 + 2 * HOUR);
    expect(report.incremental).toBe("failed");
    expect(((await (await get("/launches")).json()) as { dataAsOf: unknown }).dataAsOf).toBe("2026-12-10T13:00:00.000Z");
  });

  it("reports dataAsOf as null, with no Launches, before any successful poll", async () => {
    const body = await (await get("/launches")).json();
    expect(body).toEqual({ dataAsOf: null, launches: [] });
  });
});

describe("Date TBD and Time TBD", () => {
  type Tbd = { name: string; targetTimePrecision: string; dateTbd: boolean; timeTbd: boolean };
  const tbd = async () => {
    const { launches } = (await (await get("/launches")).json()) as { launches: Tbd[] };
    return Object.fromEntries(launches.map((l) => [l.name, { precision: l.targetTimePrecision, dateTbd: l.dateTbd, timeTbd: l.timeTbd }]));
  };

  it("counts hour or better as dated, a known day as Time TBD and anything coarser as Date TBD", async () => {
    await poll(upcoming);
    const byName = await tbd();
    expect(byName["Falcon 9 Block 5 | Synthetic In Flight"]).toEqual({ precision: "Second", dateTbd: false, timeTbd: false });
    expect(byName["Falcon 9 Block 5 | Starlink Group 12-1"]).toEqual({ precision: "Minute", dateTbd: false, timeTbd: false });
    expect(byName["Starship | Flight 12"]).toEqual({ precision: "Hour", dateTbd: false, timeTbd: false });
    expect(byName["Electron | Synthetic Payload A"]).toEqual({ precision: "Day", dateTbd: false, timeTbd: true });
    expect(byName["Falcon 9 Block 5 | Synthetic Unknown Status"]).toEqual({ precision: "Week", dateTbd: true, timeTbd: false });
    expect(byName["Falcon Heavy | Synthetic TBC"]).toEqual({ precision: "Month", dateTbd: true, timeTbd: false });
  });

  it("counts a part of a known day as Time TBD", async () => {
    const page = structuredClone(upcoming);
    page.results[0].net_precision = { id: 5, name: "Morning", abbrev: "AM", description: "Morning (local time)." };
    await poll(page);
    expect((await tbd())["Falcon 9 Block 5 | Starlink Group 12-1"]).toEqual({ precision: "Morning", dateTbd: false, timeTbd: true });
  });

  it("counts a held Launch made coarser, or given a precision not seen before, as Date TBD", async () => {
    await poll(upcoming, T0);
    // Launch 2 becomes Year precision; Launch 5 gets a precision name LL2 has not used before.
    const page = structuredClone(upcomingChanged);
    page.results[1].net_precision = { id: 99, name: "Sometime Soon", abbrev: "SS", description: "Invented." };
    await poll(page, T0 + HOUR);
    const byName = await tbd();
    expect(byName["Electron | Synthetic Payload A"]).toEqual({ precision: "Year", dateTbd: true, timeTbd: false });
    expect(byName["Starship | Flight 12"]).toEqual({ precision: "Sometime Soon", dateTbd: true, timeTbd: false });
  });
});

describe("Streams, References and Provenance", () => {
  type Item = { url: string; title: string | null; provenance: Record<string, unknown> };
  type Listed = { name: string; streams: Item[]; references: Item[]; provenance: Record<string, unknown> };
  const launchNamed = async (name: string) => {
    const { launches } = (await (await get("/launches")).json()) as { launches: Listed[] };
    return launches.find((l) => l.name === name)!;
  };

  it("lists each Launch's Streams with how each came to be attached, hiding Unverified ones", async () => {
    await poll(upcoming);
    const launch = (await liveLaunchForSource(db, U(1)))!;
    const subject = { type: "launch", id: launch.item.id } as const;

    const official = await recordAssertion(db, { type: "stream", url: "https://www.youtube.com/watch?v=official", title: "SpaceX webcast" }, {
      class: "Asserted", source: "Launch Library 2", method: "ll2-lookup", retrievedAt: "2026-12-11T03:00:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
    });
    await attach(db, subject, { type: "stream", id: official.id }, {
      class: "Asserted", source: "Launch Library 2", method: "vid_urls", retrievedAt: "2026-12-11T03:00:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
    });
    const matched = await recordDerivation(db, { type: "stream", url: "https://www.youtube.com/watch?v=thirdparty", title: null }, {
      class: "Derived", rule: "stream-match", ruleVersion: "2", derivedFrom: [launch.entityId], method: "channel+window+mission",
      retrievedAt: "2026-12-11T03:05:00.000Z",
    });
    await attach(db, subject, { type: "stream", id: matched.id }, {
      class: "Derived", rule: "stream-match", ruleVersion: "2", derivedFrom: [launch.entityId], method: "channel+window+mission",
      retrievedAt: "2026-12-11T03:05:00.000Z",
    });
    const guess = await recordUnverified(db, { type: "stream", url: "https://www.youtube.com/watch?v=guess" }, {
      class: "Unverified", source: "YouTube search", method: "search", retrievedAt: "2026-12-11T03:10:00.000Z",
    });
    await attach(db, subject, { type: "stream", id: guess.id }, {
      class: "Unverified", source: "YouTube search", method: "search", retrievedAt: "2026-12-11T03:10:00.000Z",
    });

    // Attached through the domain module without any of LL2's Stream fields.
    const bare = {
      id: expect.any(String), publisher: null, ll2Type: null, language: null, playbackKind: "open_link", hidden: false, hiddenReason: null,
      live: false,
      startTime: null, endTime: null,
    };
    const inList = await launchNamed("Falcon 9 Block 5 | Starlink Group 12-1");
    // The list leaves out the Stream we matched (#9: YouTube-derived data stays off the list until the owner decides); the Launch's page has it.
    expect(inList.streams.map((s: { url: string }) => s.url)).toEqual(["https://www.youtube.com/watch?v=official"]);
    const listed = ((await (await get(`/launches/${(inList as unknown as { id: string }).id}`)).json()) as { launch: Listed }).launch;
    // A Stream matched from YouTube ranks as an Unofficial Webcast, so it is above LL2's Stream, which has no type.
    expect(listed.streams).toEqual([
      {
        ...bare,
        url: "https://www.youtube.com/watch?v=thirdparty",
        title: null,
        provenance: {
          class: "Derived",
          agent: { kind: "rule", name: "stream-match", version: "2" },
          method: "channel+window+mission",
          retrievedAt: "2026-12-11T03:05:00.000Z",
          sourceUrl: null,
        },
      },
      {
        ...bare,
        url: "https://www.youtube.com/watch?v=official",
        title: "SpaceX webcast",
        provenance: {
          class: "Asserted",
          agent: { kind: "source", name: "Launch Library 2", version: null },
          method: "vid_urls",
          retrievedAt: "2026-12-11T03:00:00.000Z",
          sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
        },
      },
    ]);
    // Launches with nothing attached say so with an empty list.
    expect((await launchNamed("Starship | Flight 12")).streams).toEqual([]);
  });

  it("lists each Launch's References with how each came to be attached, hiding Unverified attachments", async () => {
    await poll(upcoming);
    const launch = (await liveLaunchForSource(db, U(5)))!;
    const subject = { type: "launch", id: launch.item.id } as const;
    const ll2 = {
      class: "Asserted", source: "Launch Library 2", method: "info_urls", retrievedAt: "2026-12-11T04:00:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(5)}/`,
    } as const;

    const wiki = await recordAssertion(db, { type: "reference", url: "https://en.wikipedia.org/wiki/SpaceX_Starship", title: "Wikipedia" }, ll2);
    await attach(db, subject, { type: "reference", id: wiki.id }, ll2);
    // The page is asserted, but nothing backs attaching it to this Launch.
    const other = await recordAssertion(db, { type: "reference", url: "https://example.org/some-other-flight", title: "Elsewhere" }, ll2);
    await attach(db, subject, { type: "reference", id: other.id }, {
      class: "Unverified", source: "web search", method: "search", retrievedAt: "2026-12-11T04:05:00.000Z",
    });

    const listed = await launchNamed("Starship | Flight 12");
    expect(listed.references).toEqual([
      {
        id: String(wiki.id),
        url: "https://en.wikipedia.org/wiki/SpaceX_Starship",
        title: "Wikipedia",
        kind: null,
        about: null,
        aboutName: null,
        provenance: {
          class: "Asserted",
          agent: { kind: "source", name: "Launch Library 2", version: null },
          method: "info_urls",
          retrievedAt: "2026-12-11T04:00:00.000Z",
          sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(5)}/`,
          fields: [],
        },
      },
    ]);
    expect(listed.streams).toEqual([]);
    expect((await launchNamed("Falcon Heavy | Synthetic TBC")).references).toEqual([]);
  });

  it("gives each Launch a Provenance summary from the poll that last changed it", async () => {
    await poll(upcoming, T0);
    const ll2 = { kind: "source", name: "Launch Library 2", version: null };
    expect((await launchNamed("Falcon 9 Block 5 | Starlink Group 12-1")).provenance).toEqual({
      class: "Asserted",
      agent: ll2,
      method: "ll2-sweep",
      retrievedAt: "2026-12-10T12:00:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
    });

    // The incremental poll delays Launch 1 and leaves Launch 5 as it was.
    await poll(upcomingChanged, T0 + HOUR);
    expect((await launchNamed("Falcon 9 Block 5 | Starlink Group 12-1")).provenance).toEqual({
      class: "Asserted",
      agent: ll2,
      method: "ll2-incremental",
      retrievedAt: "2026-12-10T13:00:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
    });
    expect((await launchNamed("Starship | Flight 12")).provenance).toMatchObject({
      method: "ll2-sweep",
      retrievedAt: "2026-12-10T12:00:00.000Z",
    });
  });
});

describe("conditional GET", () => {
  it("answers 304 to a request carrying the current ETag, until a poll changes the data", async () => {
    await poll(upcoming, T0);
    const first = await get("/launches");
    const etag = first.headers.get("etag");
    expect(etag).toMatch(/^"[^"]+"$/);
    expect(first.headers.get("cache-control")).toBe("no-cache");

    const unchanged = await get("/launches", { "If-None-Match": etag! });
    expect(unchanged.status).toBe(304);
    expect(await unchanged.text()).toBe("");
    expect(unchanged.headers.get("etag")).toBe(etag);

    // A client may send every ETag it holds.
    const listed = await get("/launches", { "If-None-Match": `"something-older", ${etag}` });
    expect(listed.status).toBe(304);

    await poll(upcomingChanged, T0 + HOUR);
    const changed = await get("/launches", { "If-None-Match": etag! });
    expect(changed.status).toBe(200);
    expect(changed.headers.get("etag")).not.toBe(etag);
    expect(((await changed.json()) as { dataAsOf: string }).dataAsOf).toBe("2026-12-10T13:00:00.000Z");
  });
});

describe("GET /launches/:id", () => {
  type Listed = { id: string; name: string };

  it("returns one Launch exactly as the list shows it, with dataAsOf and an ETag", async () => {
    await poll(upcoming);
    const list = (await (await get("/launches")).json()) as { launches: Listed[] };
    const listed = list.launches.find((l) => l.name === "Starship | Flight 12")!;

    const res = await get(`/launches/${listed.id}`);
    expect(res.status).toBe(200);
    expect(res.headers.get("etag")).toMatch(/^"[^"]+"$/);
    // The page carries the pictures from NASA's library (#31); the list does not.
    expect(await res.json()).toEqual({ dataAsOf: "2026-12-10T12:00:00.000Z", launch: { ...listed, timeline: null, images: [] } });
  });

  it("answers 404 for an id we do not hold and for anything that is not one of our Launch ids", async () => {
    await poll(upcoming);
    for (const path of ["/launches/999999", "/launches/0", "/launches/007", "/launches/1.5", "/launches/abc", `/launches/${U(1)}`, "/launches/"]) {
      expect((await get(path)).status, path).toBe(404);
    }
  });

  it("answers 404 for an Unverified Launch, which is never shown", async () => {
    const { id } = await recordUnverified(db, { type: "launch", name: "Rumoured flight", targetTime: "2026-12-30T00:00:00Z", targetTimePrecision: "Day" }, {
      class: "Unverified", source: "forum post", method: "search", retrievedAt: "2026-12-10T12:00:00.000Z",
    });
    expect((await get(`/launches/${id}`)).status).toBe(404);
  });

  it("still returns a Launch that has ended, which the list no longer shows", async () => {
    await poll(upcoming, T0);
    // Six hours later a sweep misses Launches 3, 4 and 9; a minute after that the poller looks
    // each up by id. Launch 3 has ended (Launch Successful); LL2 no longer has 4 and 9.
    const ll2 = (url: URL) => {
      if (url.pathname === "/2.3.0/launches/upcoming/") {
        if (url.searchParams.has("last_updated__gte")) return { count: 0, next: null, previous: null, results: [] };
        return url.searchParams.get("offset") === "4" ? sweepPage2 : sweepPage1;
      }
      return url.pathname === `/2.3.0/launches/${U(3)}/` ? lookupEnded : undefined;
    };
    expect((await poll(ll2, T0 + 6 * HOUR)).absentFlagged).toBe(3);
    expect((await poll(ll2, T0 + 6 * HOUR + 60_000)).lookupsDone).toBe(3);

    const list = (await (await get("/launches")).json()) as { launches: { name: string }[] };
    expect(list.launches.map((l) => l.name)).not.toContain("Falcon 9 Block 5 | Synthetic Success");
    expect(list.launches).toHaveLength(7);

    const ended = (await liveLaunchForSource(db, U(3)))!;
    const res = await get(`/launches/${ended.item.id}`);
    expect(res.status).toBe(200);
    expect(((await res.json()) as { launch: Record<string, unknown> }).launch).toMatchObject({
      name: "Falcon 9 Block 5 | Synthetic Success",
      status: "Launch Successful",
    });
  });
});

describe("Scrubbed tries (#6)", () => {
  // A SYNTHETIC sequence: fixture Launch 1 at Dec 5 10:00, then moved later while the try was under way.
  const launch1 = (net: string, precision = "Minute") => ({
    ...upcoming.results[0],
    net,
    window_start: net,
    window_end: net,
    net_precision: { id: 1, name: precision, abbrev: "", description: "" },
  });
  const pageOf = (...results: unknown[]) => ({ count: results.length, next: null, previous: null, results });
  const at = (iso: string) => Date.parse(iso);
  const body = async (path: string) => (await (await get(path)).json()) as Record<string, any>;

  it("shows the scrub's evidence and Provenance, and links each try to the previous and the next", async () => {
    await poll(pageOf(launch1("2026-12-05T10:00:00Z")), at("2026-12-04T12:00:00Z"));
    const a = (await liveLaunchForSource(db, U(1)))!.item.id;
    await poll(pageOf(launch1("2026-12-06T10:00:00Z")), at("2026-12-05T07:30:00Z"));
    const b = (await liveLaunchForSource(db, U(1)))!.item.id;
    await poll(pageOf(launch1("2026-12-07T10:00:00Z")), at("2026-12-06T09:00:00Z"));
    const c = (await liveLaunchForSource(db, U(1)))!.item.id;

    const first = (await body(`/launches/${a}`)).launch;
    expect(first).toMatchObject({
      targetTime: "2026-12-05T10:00:00Z",
      status: "Go for Launch", // the last status LL2 gave the try; the scrub is ours, shown beside it
      previousLaunchId: null,
      nextLaunchId: String(b),
      scrub: {
        evidence: "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
        provenance: {
          class: "Derived",
          agent: { kind: "rule", name: "scrub-inference", version: "1" },
          method: "target-time-moved",
          retrievedAt: "2026-12-05T07:30:00.000Z",
          sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
        },
      },
    });
    expect((await body(`/launches/${b}`)).launch).toMatchObject({
      previousLaunchId: String(a),
      nextLaunchId: String(c),
      scrub: { evidence: "Scrub inferred: moved to Dec 7 2026, 10:00 UTC, 1 h before the target of Dec 6 2026, 10:00 UTC" },
    });
    const latest = (await body(`/launches/${c}`)).launch;
    expect(latest).toMatchObject({ previousLaunchId: String(b), nextLaunchId: null, scrub: null });

    // The list shows only the live try.
    const listed = (await body("/launches")).launches;
    expect(listed.map((l: { id: string }) => l.id)).toEqual([String(c)]);
    expect({ ...latest, timeline: undefined, images: undefined }).toEqual(listed[0]);
  });

  it("lists a scrubbed try still waiting for its next try, marked as scrubbed", async () => {
    await poll(pageOf(launch1("2026-12-05T10:00:00Z")), at("2026-12-04T12:00:00Z"));
    await poll(pageOf(launch1("2026-12-31T00:00:00Z", "Year")), at("2026-12-05T07:30:00Z"));
    const [only] = (await body("/launches")).launches;
    expect(only).toMatchObject({ targetTime: "2026-12-05T10:00:00Z", previousLaunchId: null, nextLaunchId: null });
    expect(only.scrub.evidence).toBe(
      "Scrub inferred: moved to 2026 (Year), 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
    );
  });

  it("a Launch never scrubbed has no scrub and no links", async () => {
    await poll(upcoming);
    const launches = (await body("/launches")).launches;
    for (const l of launches) expect(l).toMatchObject({ scrub: null, previousLaunchId: null, nextLaunchId: null });
  });
});
