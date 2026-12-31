import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { upcomingLaunches } from "../src/api/launches";
import { runTick } from "../src/ll2/poller";
import { recentAgeing } from "../src/ll2/planner";
import { parseRecentHorizonHours, parseSettings } from "../src/ll2/settings";
import { DEFAULT_RANKING } from "../src/streams";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// Recent Launches stay in the list (#47): flown and scrubbed ones inside a horizon after their Target time, and
// the poller's part in ageing them out of a stored copy. The clock is injected; no live calls.

const db = env.DB;
const HOUR = 3_600_000;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const settings = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key", LL2_CALLS_PER_HOUR: "60" });
const U = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

async function poll(page: unknown, now = T0) {
  const fetchFake = (async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname === "/2.3.0/launches/upcoming/" ? Response.json(page) : Response.json({}, { status: 404 })) as typeof fetch;
  return runTick({ db, settings, fetch: fetchFake, now: () => now, log: () => {} });
}

const names = async (cutoff?: string) => (await upcomingLaunches(db, DEFAULT_RANKING, cutoff)).map((l) => l.name);
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<number>("version"))!;

beforeEach(async () => {
  const tables = ["place_weather", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("the list's scope", () => {
  it("keeps a Launch that flew in the list after the poller stops calling it upcoming, until the horizon", async () => {
    await poll(upcoming);
    // The poller has learned that every Launch has ended or gone.
    await db.prepare("UPDATE launch_poll_state SET upcoming = 0").run();

    expect(await names()).toEqual([]);
    // The fixture's outcomes: Deployed 02:00, Partial 04:00, Failure 05:00, Success 06:00 on the 10th.
    expect(await names("2026-12-10T03:00:00.000Z")).toEqual([
      "Electron | Synthetic Partial",
      "Vulcan VC4S | Synthetic Failure",
      "Falcon 9 Block 5 | Synthetic Success",
    ]);
    expect(await names("2026-12-10T06:00:01.000Z")).toEqual([]);
  });

  it("never adds a Launch that has no outcome and is no longer upcoming", async () => {
    await poll(upcoming);
    await db.prepare("UPDATE launch_poll_state SET upcoming = 0").run();

    // A cutoff before everything: the Go, On Hold and In Flight Launches are not flown, so they are not recent.
    const listed = await names("2026-01-01T00:00:00.000Z");
    expect(listed).toEqual(expect.arrayContaining(["Falcon 9 Block 5 | Synthetic Success", "Electron | Synthetic Partial"]));
    expect(listed).not.toContain("Falcon 9 Block 5 | Starlink Group 12-1");
    expect(listed).not.toContain("Falcon 9 Block 5 | Synthetic In Flight");
  });

  it("lists a Launch once, though it is both upcoming and recent", async () => {
    await poll(upcoming);

    const withRecent = await names("2026-01-01T00:00:00.000Z");

    expect(withRecent.length).toBe(new Set(withRecent).size);
    expect(withRecent).toEqual(await names());
  });
});

describe("a scrubbed try", () => {
  const launch1 = (net: string) => ({
    ...upcoming.results[0],
    net,
    window_start: net,
    window_end: net,
    net_precision: { id: 1, name: "Minute", abbrev: "", description: "" },
  });
  const pageOf = (...results: unknown[]) => ({ count: results.length, next: null, previous: null, results });

  it("stays listed beside its next try while inside the horizon, and leaves after it", async () => {
    await poll(pageOf(launch1("2026-12-05T10:00:00Z")), Date.parse("2026-12-04T12:00:00Z"));
    await poll(pageOf(launch1("2026-12-06T10:00:00Z")), Date.parse("2026-12-05T07:30:00Z"));

    // The first try was scrubbed and the second is live. Only the live one is upcoming.
    expect(await names()).toHaveLength(1);
    // Inside the horizon of the scrubbed try's frozen Target time (Dec 5 10:00): both, by Target time.
    const both = await upcomingLaunches(db, DEFAULT_RANKING, "2026-12-05T00:00:00.000Z");
    expect(both.map((l) => l.targetTime)).toEqual(["2026-12-05T10:00:00Z", "2026-12-06T10:00:00Z"]);
    expect(both[0]).toMatchObject({ state: "scrubbed", nextLaunchId: both[1]!.id });
    expect(both[1]).toMatchObject({ previousLaunchId: both[0]!.id });
    // After it, only the live try.
    expect((await upcomingLaunches(db, DEFAULT_RANKING, "2026-12-05T10:00:01.000Z")).map((l) => l.targetTime)).toEqual(["2026-12-06T10:00:00Z"]);
  });
});

describe("ageing out of a stored copy", () => {
  // Two Launches only, so a tick stays well inside the Worker's query budget for one invocation (a heavy tick skips the
  // wake-time step, as ll2/poller.ts says, and the next one makes it up).
  const small = {
    count: 2,
    next: null,
    previous: null,
    results: [
      upcoming.results.find((r) => r.name?.endsWith("Synthetic Deployed"))!, // 02:00 on the 10th
      upcoming.results.find((r) => r.name?.endsWith("Starlink Group 12-1"))!,
    ],
  };

  it("counts a Launch that crossed the horizon since the last look, and says when the next one will", async () => {
    await poll(upcoming);
    // Horizon 48 h: Deployed 02:00, Partial 04:00, Failure 05:00, Success 06:00 on the 10th leave on the 12th.
    const before = await recentAgeing(db, Date.parse("2026-12-12T01:00:00Z"), Date.parse("2026-12-11T00:00:00Z"), 48);
    expect(before).toEqual({ crossed: 0, nextLeavesAt: Date.parse("2026-12-12T02:00:00Z") });

    const during = await recentAgeing(db, Date.parse("2026-12-12T04:30:00Z"), Date.parse("2026-12-12T01:00:00Z"), 48);
    expect(during).toEqual({ crossed: 2, nextLeavesAt: Date.parse("2026-12-12T05:00:00Z") });

    const after = await recentAgeing(db, Date.parse("2026-12-12T07:00:00Z"), Date.parse("2026-12-12T04:30:00Z"), 48);
    expect(after).toEqual({ crossed: 2, nextLeavesAt: null });

    // Looked at again with nothing newly crossed: nothing counted.
    expect((await recentAgeing(db, Date.parse("2026-12-12T08:00:00Z"), Date.parse("2026-12-12T07:00:00Z"), 48)).crossed).toBe(0);
  });

  it("bumps the read version once when a Launch leaves, and not on a tick that changes nothing", async () => {
    await poll(small, T0);
    await poll(small, Date.parse("2026-12-10T13:00:00Z"));
    const base = await version();

    // A tick before anything ages out leaves the version alone.
    await poll(small, Date.parse("2026-12-10T14:00:00Z"));
    expect(await version()).toBe(base);

    // Deployed (02:00 on the 10th) is past its 48 hours at 02:00 on the 12th. A tick that is too heavy to store its
    // wake time leaves the look to the next one, so go on until one has made it.
    for (const t of ["2026-12-12T02:10:00Z", "2026-12-12T02:40:00Z", "2026-12-12T03:10:00Z"]) await poll(small, Date.parse(t));
    const bumped = await version();
    expect(bumped).toBe(base + 1);

    // Later ticks, with nothing newly past the horizon, do not.
    await poll(small, Date.parse("2026-12-12T04:10:00Z"));
    await poll(small, Date.parse("2026-12-12T05:10:00Z"));
    expect(await version()).toBe(bumped);
  });

  it("wakes the poller at the moment the next recent Launch leaves, not an idle interval later", async () => {
    // Only the Launch that has flown, so no upcoming one makes the poller hot and wake sooner anyway.
    const flown = { ...small, count: 1, results: [small.results[0]] };
    await poll(flown, T0);
    await poll(flown, Date.parse("2026-12-10T13:00:00Z"));
    // Far from the leave time the poller's own schedule decides when to wake.
    const far = await db.prepare("SELECT value FROM poll_state WHERE key = 'next_due_at'").first<string>("value");
    expect(Date.parse(far!)).toBeLessThan(Date.parse("2026-12-12T02:00:00Z"));

    // Half an hour before Deployed leaves (02:00 on the 12th), the next wake would be an hour on: it is brought forward.
    for (const t of ["2026-12-12T01:00:00Z", "2026-12-12T01:30:00Z"]) await poll(flown, Date.parse(t));
    const due = await db.prepare("SELECT value FROM poll_state WHERE key = 'next_due_at'").first<string>("value");
    expect(due).toBe("2026-12-12T02:00:00.000Z");
  });
});

describe("the horizon setting", () => {
  it("is 48 hours unless set, and must be a whole number of hours", () => {
    expect(parseRecentHorizonHours({})).toBe(48);
    expect(parseRecentHorizonHours({ LL2_RECENT_HORIZON_HOURS: "24" })).toBe(24);
    expect(() => parseRecentHorizonHours({ LL2_RECENT_HORIZON_HOURS: "0" })).toThrow();
    expect(() => parseRecentHorizonHours({ LL2_RECENT_HORIZON_HOURS: "1.5" })).toThrow();
  });
});
