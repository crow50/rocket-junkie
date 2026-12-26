import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { getItem, getLaunchHistory, liveLaunchForSource } from "../src/domain";
import type { Normalizer } from "../src/ll2/normalizers";
import { DEFAULT_NORMALIZERS } from "../src/ll2/normalizers";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import { getLaunchPollState, getPollState } from "../src/ll2/state";
import lookupEnded from "./fixtures/ll2/synthetic/lookup-ended.json";
import lookupNotFound from "./fixtures/ll2/synthetic/lookup-not-found.json";
import lookupOutside from "./fixtures/ll2/synthetic/lookup-outside-window.json";
import sweepPage1 from "./fixtures/ll2/synthetic/sweep-page-1.json";
import sweepPage2 from "./fixtures/ll2/synthetic/sweep-page-2.json";
import upcomingChanged from "./fixtures/ll2/synthetic/upcoming-normal-changed.json";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

const db = env.DB;
const MIN = 60_000;
const HOUR = 60 * MIN;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;
const baseEnv = { APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key" };

type Reply = unknown | Response | ((url: URL) => unknown | Response);
interface FakeLl2 {
  incremental?: Reply;
  sweep?: Reply;
  lookups?: Record<string, Reply>;
}
interface SentRequest {
  at: number;
  url: URL;
  headers: Headers;
}

/** A fake Launch Library 2 serving fixtures. Records every request; makes no live calls. */
function harness(fake: FakeLl2, settingsEnv: Record<string, string> = {}, normalizers?: Normalizer[]) {
  let clock = T0;
  const requests: SentRequest[] = [];
  const reply = async (r: Reply | undefined, url: URL): Promise<Response> => {
    const v = await (typeof r === "function" ? (r as (u: URL) => unknown)(url) : r);
    if (v instanceof Response) return v.clone();
    if (v === undefined) return Response.json({ detail: "Not found" }, { status: 404 });
    return Response.json(v);
  };
  const fetchFake = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    requests.push({ at: clock, url, headers: new Headers(init?.headers) });
    const lookup = url.pathname.match(/^\/2\.3\.0\/launches\/([^/]+)\/$/);
    if (lookup && lookup[1] !== "upcoming") return reply(fake.lookups?.[lookup[1]], url);
    if (url.pathname === "/2.3.0/launches/upcoming/") {
      return reply(url.searchParams.has("last_updated__gte") ? fake.incremental : fake.sweep, url);
    }
    return new Response("unexpected", { status: 400 });
  }) as typeof fetch;
  const settings = parseSettings({ ...baseEnv, ...settingsEnv });
  return {
    fake,
    requests,
    settings,
    get now() {
      return clock;
    },
    set now(t: number) {
      clock = t;
    },
    tick: () => runTick({ db, settings, fetch: fetchFake, now: () => clock, normalizers, log: () => {} }),
  };
}

const emptyPage = { count: 0, next: null, previous: null, results: [] };

const DATA_TABLES = [
  "prov_agent",
  "prov_activity",
  "prov_entity",
  "prov_derivation",
  "pad",
  "launch",
  "launch_history",
  "launch_poll_state",
];
async function snapshot() {
  const out: Record<string, unknown[]> = {};
  for (const t of DATA_TABLES) out[t] = (await db.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all()).results;
  return out;
}
// D1 storage is shared by the tests in a file, so each test starts from empty tables.
beforeEach(async () => {
  const tables = ["launch_timeline", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

const live = async (n: number) => liveLaunchForSource(db, U(n));

describe("storing Launches from a poll", () => {
  it("stores only Launches inside the window with precision Month or finer, and counts the rest", async () => {
    const h = harness({ sweep: upcoming });
    const report = await h.tick();
    expect(report.sweep).toBe("ok");
    for (let n = 1; n <= 10; n++) expect(await live(n), `Launch ${n}`).not.toBeNull();
    for (const n of [20, 21, 22, 23, 30]) expect(await live(n), `Launch ${n}`).toBeNull();
    expect(report.counts).toMatchObject({ received: 15, malformed: 1, coarsePrecision: 3, unrecognisedPrecision: 1, created: 10 });
  });

  it("stores Launch and Pad with Asserted Provenance and the window, rocket, agency and mission", async () => {
    const h = harness({ sweep: upcoming });
    await h.tick();
    const launch = await live(1);
    expect(launch?.item).toMatchObject({
      name: "Falcon 9 Block 5 | Starlink Group 12-1",
      targetTime: "2026-12-12T03:15:00Z",
      targetTimePrecision: "Minute",
      status: "Go for Launch",
      statusSourceId: "1",
      statusAbbrev: "Go",
      windowStart: "2026-12-12T03:15:00Z",
      windowEnd: "2026-12-12T07:45:00Z",
      rocketName: "Falcon 9 Block 5",
      agencyName: "SpaceX",
      agencySourceId: "121",
      missionName: "Starlink Group 12-1",
      missionDescription: "A batch of satellites for the Starlink mega-constellation.",
    });
    expect(launch?.provenance).toMatchObject({
      class: "Asserted",
      agent: { kind: "source", name: "Launch Library 2" },
      method: "ll2-sweep",
      retrievedAt: new Date(T0).toISOString(),
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${U(1)}/`,
    });
    const pad = await getItem(db, "pad", launch!.item.padId!);
    expect(pad?.item).toMatchObject({ name: "Space Launch Complex 40", latitude: 28.56194122, longitude: -80.57735736, sourceId: "80" });
    expect(pad?.provenance).toMatchObject({ class: "Asserted", sourceUrl: "https://ll.thespacedevs.com/2.3.0/pads/80/" });
    // Several Launches share one Pad record.
    expect((await live(3))?.item.padId).toBe(launch!.item.padId);
  });

  it("stores every known status and an unseen one exactly as given", async () => {
    const h = harness({ sweep: upcoming });
    await h.tick();
    const expected: [number, string, string, string][] = [
      [1, "1", "Go for Launch", "Go"],
      [2, "2", "To Be Determined", "TBD"],
      [3, "3", "Launch Successful", "Success"],
      [4, "4", "Launch Failure", "Failure"],
      [5, "5", "On Hold", "Hold"],
      [6, "6", "Launch in Flight", "In Flight"],
      [7, "7", "Launch was a Partial Failure", "Partial Failure"],
      [8, "8", "To Be Confirmed", "TBC"],
      [9, "9", "Payload Deployed", "Deployed"],
      [10, "99", "Launch Postponed Indefinitely", "PPI"],
    ];
    for (const [n, id, name, abbrev] of expected) {
      expect((await live(n))?.item, `Launch ${n}`).toMatchObject({ statusSourceId: id, status: name, statusAbbrev: abbrev });
    }
  });

  it("stores precision as given and a Launch with no mission has none", async () => {
    const h = harness({ sweep: upcoming });
    await h.tick();
    expect((await live(2))?.item.targetTimePrecision).toBe("Day");
    expect((await live(6))?.item.targetTimePrecision).toBe("Second");
    expect((await live(10))?.item.targetTimePrecision).toBe("Week");
    expect((await live(8))?.item).toMatchObject({ targetTimePrecision: "Month", missionName: null, missionDescription: null });
  });

  it("replaying the same response twice changes nothing and adds no history", async () => {
    const h = harness({ sweep: upcoming, incremental: upcoming });
    await h.tick();
    const before = await snapshot();
    h.now = T0 + 6 * HOUR; // both a sweep and an incremental poll are due
    const report = await h.tick();
    expect(report).toMatchObject({ incremental: "ok", sweep: "ok" });
    expect(await snapshot()).toEqual(before);
  });
});

describe("incremental polls", () => {
  it("clear a detail field LL2 explicitly emptied, such as a mission removed by mistake", async () => {
    const withoutMission = structuredClone(upcomingChanged);
    (withoutMission.results[1] as { mission: unknown }).mission = null; // Launch 5
    const h = harness({ sweep: upcoming, incremental: withoutMission });
    await h.tick();
    expect((await live(5))?.item.missionName).toBe("Flight 12");
    h.now = T0 + 2 * MIN;
    await h.tick();
    expect((await live(5))?.item).toMatchObject({ missionName: null, missionDescription: null, rocketName: "Starship" });
  });

  it("ask only for changes since the cursor minus the overlap, within the window, at the explicit detail level", async () => {
    const h = harness({ sweep: upcoming, incremental: emptyPage });
    await h.tick();
    h.now = T0 + 2 * MIN;
    expect((await h.tick()).incremental).toBe("ok");
    const req = h.requests.at(-1)!.url;
    expect(req.origin + req.pathname).toBe("https://ll.thespacedevs.com/2.3.0/launches/upcoming/");
    expect(req.searchParams.get("mode")).toBe("normal");
    expect(req.searchParams.get("last_updated__gte")).toBe(new Date(T0 - 5 * MIN).toISOString());
    expect(req.searchParams.get("net__lte")).toBe(new Date(T0 + 2 * MIN + 90 * 24 * HOUR).toISOString());
  });

  it("keep the earlier target time and status when they change, and add nothing for an unchanged Launch", async () => {
    const h = harness({ sweep: upcoming, incremental: upcomingChanged });
    await h.tick();
    h.now = T0 + 2 * MIN;
    await h.tick();

    const one = await live(1);
    expect(one?.item).toMatchObject({ targetTime: "2026-12-13T03:15:00Z", status: "To Be Confirmed", statusSourceId: "8" });
    expect(one?.provenance.method).toBe("ll2-incremental");
    const history = await getLaunchHistory(db, one!.item.id);
    expect(history.map((e) => [e.field, e.value])).toEqual([
      ["target_time", "2026-12-12T03:15:00Z"],
      ["status", "Go for Launch"],
    ]);
    expect(await getLaunchHistory(db, (await live(5))!.item.id)).toEqual([]);
    expect((await live(5))?.provenance.method).toBe("ll2-sweep");
  });

  it("mark a held Launch whose target became coarser than Month as outside the window, without deleting it", async () => {
    const h = harness({ sweep: upcoming, incremental: upcomingChanged });
    await h.tick();
    h.now = T0 + 2 * MIN;
    await h.tick();
    const two = await live(2);
    expect(two?.item.targetTimePrecision).toBe("Year");
    expect(await getLaunchPollState(db, two!.item.id)).toMatchObject({ inWindow: false, upcoming: true });
  });
});

describe("sweeps and Launches that disappear", () => {
  const sweepPages = (url: URL) => (url.searchParams.get("offset") === "4" ? sweepPage2 : sweepPage1);

  it("follow pagination across the whole window", async () => {
    const h = harness({ sweep: sweepPages });
    const report = await h.tick();
    expect(report.sweep).toBe("ok");
    const sweeps = h.requests.filter((r) => r.url.pathname.endsWith("/upcoming/"));
    expect(sweeps).toHaveLength(2);
    expect(sweeps[0].url.searchParams.get("last_updated__gte")).toBeNull();
    expect(sweeps[0].url.searchParams.get("mode")).toBe("normal");
    expect(sweeps[0].url.searchParams.get("net__lte")).toBe(new Date(T0 + 90 * 24 * HOUR).toISOString());
    expect(sweeps[1].url.searchParams.get("offset")).toBe("4");
    expect((await getPollState(db)).sweepPages).toBe(2);
    for (const n of [1, 2, 5, 6, 7, 8, 10]) expect(await live(n)).not.toBeNull();
  });

  it("look up each absent Launch once by id: ended, outside the window, or gone", async () => {
    const h = harness(
      {
        sweep: upcoming,
        incremental: emptyPage,
        lookups: { [U(3)]: lookupEnded, [U(4)]: lookupOutside, [U(9)]: Response.json(lookupNotFound, { status: 404 }) },
      },
      { LL2_CALLS_PER_HOUR: "60" },
    );
    await h.tick();
    // Six hours later the sweep misses Launches 3, 4 and 9.
    h.fake.sweep = sweepPages;
    h.now = T0 + 6 * HOUR;
    expect((await h.tick()).absentFlagged).toBe(3);
    h.now += MIN;
    expect((await h.tick()).lookupsDone).toBe(3);

    // Other Launches may be looked up for their Streams (#7); these three are the missing ones.
    const missing = [3, 4, 9].map((n) => `/2.3.0/launches/${U(n)}/`);
    const absentLookups = () => h.requests.filter((r) => missing.includes(r.url.pathname));
    const lookups = absentLookups();
    expect(lookups.map((r) => r.url.pathname).sort()).toEqual(missing);
    expect(lookups.every((r) => r.url.searchParams.get("mode") === "normal")).toBe(true);

    const ended = await live(3);
    expect(ended?.item.status).toBe("Launch Successful");
    expect(await getLaunchPollState(db, ended!.item.id)).toMatchObject({ upcoming: false, lookupPending: false });

    const outside = await live(4);
    expect(outside?.item).toMatchObject({ targetTime: "2027-06-01T00:00:00Z", status: "To Be Determined" });
    expect(await getLaunchPollState(db, outside!.item.id)).toMatchObject({ inWindow: false, upcoming: true, lookupPending: false });

    const gone = await live(9);
    expect(gone?.item.status).toBe("Payload Deployed"); // keeps the last status we saw
    expect(await getLaunchPollState(db, gone!.item.id)).toMatchObject({ upcoming: false, lookupPending: false });

    // Each is looked up once only, even after more ticks and another sweep.
    for (let i = 0; i < 10; i++) {
      h.now += 40 * MIN;
      await h.tick();
    }
    expect(absentLookups()).toHaveLength(3);
  });

  it("keep going when one lookup fails, and end a Launch whose lookup is malformed", async () => {
    const h = harness(
      {
        sweep: upcoming,
        incremental: emptyPage,
        lookups: {
          [U(3)]: new Response("bad request", { status: 400 }),
          [U(4)]: { id: U(4), name: null },
          [U(9)]: Response.json(lookupNotFound, { status: 404 }),
        },
      },
      { LL2_CALLS_PER_HOUR: "60" },
    );
    await h.tick();
    h.fake.sweep = sweepPages;
    h.now = T0 + 6 * HOUR;
    await h.tick();
    h.now += MIN;
    const report = await h.tick();
    expect(report.lookupsDone).toBe(3);
    expect((await getPollState(db)).backoffUntil).toBeNull();
    for (const n of [3, 4, 9]) {
      expect(await getLaunchPollState(db, (await live(n))!.item.id), `Launch ${n}`).toMatchObject({ lookupPending: false });
    }
    expect(await getLaunchPollState(db, (await live(4))!.item.id)).toMatchObject({ upcoming: false });
  });

  it("estimate a sweep's size from LL2's count on its first page, even if the sweep then fails", async () => {
    const h = harness({ sweep: (url: URL) => (url.searchParams.get("offset") === "4" ? new Response("down", { status: 503 }) : sweepPage1) });
    const report = await h.tick();
    expect(report.sweep).toBe("failed");
    expect(await getPollState(db)).toMatchObject({ sweepPages: 2, lastSweepAt: null });
  });

  it("raise the detail level for a single lookup when asked", async () => {
    const { Ll2Client } = await import("../src/ll2/client");
    const { CallBudget } = await import("../src/ll2/schedule");
    const h = harness({});
    const client = new Ll2Client({ db, settings: h.settings, fetch, now: () => T0, budget: new CallBudget(15, 1, []) });
    expect(new URL(client.lookupUrl("abc", "detailed")).searchParams.get("mode")).toBe("detailed");
    expect(new URL(client.lookupUrl("abc")).searchParams.get("mode")).toBe("normal");
  });
});

/** The largest number of calls in any 60-minute window. */
function maxPerHour(times: number[]): number {
  let max = 0;
  for (const t of times) max = Math.max(max, times.filter((u) => u > t - HOUR && u <= t).length);
  return max;
}
const kindOf = (r: SentRequest) =>
  !r.url.pathname.endsWith("/upcoming/") ? "lookup" : r.url.searchParams.has("last_updated__gte") ? "incremental" : "sweep";

// Launch 1 (two days out) and Launch 6 (in flight, no final outcome yet): polling stays hot.
const onePage = (results: unknown[]) => ({ ...upcoming, count: results.length, results });
const hotPage = onePage(upcoming.results.filter((l) => l.id === U(1) || l.id === U(6)));
const SIMULATION_TIMEOUT = 60_000;

describe("cadence and call budget", () => {
  it("polls hourly and sweeps every 6 hours when nothing is near its target time", async () => {
    const idle = onePage(upcoming.results.filter((l) => l.id === U(1))); // target 2026-12-12
    const h = harness({ sweep: idle, incremental: emptyPage });
    for (let m = 0; m < 24 * 60; m++) {
      h.now = T0 - 30 * HOUR + m * MIN; // a day ending well before Launch 1's lead time
      await h.tick();
    }
    const kinds = h.requests.map(kindOf);
    expect(kinds.filter((k) => k === "incremental")).toHaveLength(24);
    expect(kinds.filter((k) => k === "sweep")).toHaveLength(4);
  }, SIMULATION_TIMEOUT);

  it("polls about every 5 minutes near a target time and never exceeds the budget in any 60 minutes", async () => {
    // Launch 6 is in flight with no final outcome, so polling stays hot all day.
    const h = harness({ sweep: hotPage, incremental: hotPage });
    for (let m = 0; m < 24 * 60; m++) {
      h.now = T0 + m * MIN;
      await h.tick();
    }
    const times = h.requests.map((r) => r.at);
    expect(maxPerHour(times)).toBeLessThanOrEqual(15);
    const incrementals = h.requests.filter((r) => kindOf(r) === "incremental");
    expect(incrementals.length).toBeGreaterThanOrEqual(24 * 11);
    const gaps = incrementals.slice(1).map((r, i) => r.at - incrementals[i].at);
    expect(Math.max(...gaps)).toBeLessThanOrEqual(6 * MIN);
    expect(h.requests.filter((r) => kindOf(r) === "sweep").length).toBeGreaterThanOrEqual(4);
  }, SIMULATION_TIMEOUT);

  it("when the budget is short, sweeps and lookups give way and incremental polls slow rather than exceed it", async () => {
    const h = harness({ sweep: hotPage, incremental: hotPage }, { LL2_CALLS_PER_HOUR: "10" });
    for (let m = 0; m < 12 * 60; m++) {
      h.now = T0 + m * MIN;
      await h.tick();
    }
    const kinds = h.requests.map(kindOf);
    expect(maxPerHour(h.requests.map((r) => r.at))).toBeLessThanOrEqual(10);
    expect(kinds.filter((k) => k === "sweep")).toHaveLength(1); // only the first, before polling turned hot
    expect(kinds.filter((k) => k === "incremental").length).toBeGreaterThan(12 * 9);
  }, SIMULATION_TIMEOUT);

  it("budgets every request, sending the User-Agent from settings and the API key", async () => {
    const h = harness({ sweep: upcoming });
    await h.tick();
    const { headers, url } = h.requests[0];
    expect(url.hostname).toBe("ll.thespacedevs.com");
    expect(headers.get("User-Agent")).toBe("RocketJunkie/test (https://example.org/contact)");
    expect(headers.get("Authorization")).toBe("Token test-key");
  });
});

describe("throttling and failures", () => {
  it("backs off on 429 honouring Retry-After, leaving data and freshness untouched", async () => {
    const h = harness({ sweep: upcoming });
    await h.tick();
    h.fake.incremental = new Response("slow down", { status: 429, headers: { "Retry-After": "600" } });
    h.now = T0 + 2 * MIN;
    const before = await snapshot();
    const fresh = await getPollState(db);
    await h.tick();
    const sent = h.requests.length;
    for (let m = 1; m < 10; m++) {
      h.now = T0 + 2 * MIN + m * MIN;
      await h.tick();
    }
    expect(h.requests.length).toBe(sent); // nothing sent while backing off
    expect(await snapshot()).toEqual(before);
    const after = await getPollState(db);
    expect(after.lastIncrementalAt).toBe(fresh.lastIncrementalAt);
    expect(after.lastSweepAt).toBe(fresh.lastSweepAt);
    expect(after.backoffUntil).toBe(new Date(T0 + 12 * MIN).toISOString());

    h.fake.incremental = emptyPage;
    h.now = T0 + 12 * MIN;
    expect((await h.tick()).incremental).toBe("ok");
    expect(await getPollState(db)).toMatchObject({ consecutiveFailures: 0, lastIncrementalAt: new Date(T0 + 12 * MIN).toISOString() });
  });

  it("backs off exponentially on 5xx without Retry-After", async () => {
    const h = harness({ sweep: new Response("down", { status: 503 }) });
    const waits: number[] = [];
    for (let i = 0; i < 4; i++) {
      h.fake.sweep = new Response("down", { status: 503 });
      await h.tick();
      const until = Date.parse((await getPollState(db)).backoffUntil!);
      waits.push(until - h.now);
      h.now = until;
    }
    expect(waits).toEqual([1, 2, 4, 8].map((m) => m * MIN));
    expect((await getPollState(db)).lastSweepAt).toBeNull();
  });

  it("backs off when LL2 rejects a request, rather than repeating it every minute", async () => {
    const h = harness({ sweep: new Response("bad filter", { status: 400 }) });
    await h.tick();
    expect((await getPollState(db)).backoffUntil).toBe(new Date(T0 + MIN).toISOString());
    h.now = T0 + 30_000;
    await h.tick();
    expect(h.requests).toHaveLength(1);
  });

  it("runs one tick at a time: a tick that overlaps a running one does nothing", async () => {
    let release!: () => void;
    const gate = new Promise<void>((r) => (release = r));
    const h = harness({
      sweep: () => gate.then(() => upcoming) as unknown as Response,
    });
    const first = h.tick();
    await new Promise((r) => setTimeout(r, 20));
    h.now = T0 + MIN;
    const second = await h.tick();
    expect(second.skipped).toBe("another tick is running");
    release();
    expect((await first).sweep).toBe("ok");
    h.now = T0 + 2 * MIN;
    expect((await h.tick()).skipped).toBeUndefined();
  });

  it("records freshness only after every write of the poll has completed", async () => {
    let seen = 0;
    const failing: Normalizer = {
      name: "fails-midway",
      async normalizePage(launches) {
        for (const _ of launches) if (++seen === 5) throw new Error("write failed");
      },
    };
    const h = harness({ sweep: upcoming }, {}, [...DEFAULT_NORMALIZERS, failing]);
    await expect(h.tick()).rejects.toThrow("write failed");
    expect(await getPollState(db)).toMatchObject({ lastSweepAt: null, lastIncrementalAt: null, cursorBase: null });
  });

  it("records the start of each successful poll as its freshness", async () => {
    const h = harness({ sweep: upcoming, incremental: emptyPage });
    await h.tick();
    h.now = T0 + MIN;
    await h.tick();
    expect(await getPollState(db)).toMatchObject({
      lastSweepAt: new Date(T0).toISOString(),
      lastIncrementalAt: new Date(T0 + MIN).toISOString(),
    });
  });
});
