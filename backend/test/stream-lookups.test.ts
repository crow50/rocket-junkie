// When the poller fetches a Launch's Streams (#7, ADR-0006), observed through runTick: the lookups
// by id it sends to a fake LL2 under an injected clock. All data is synthetic (see support/fake-ll2).
import { beforeEach, describe, expect, it, vi } from "vitest";
import { getPollState } from "../src/ll2/state";
import { db, fakeLl2, HOUR, launch, MIN, read, resetDb, T0 } from "./support/fake-ll2";

// Each test steps the cron minute by minute over hours of simulated time.
vi.setConfig({ testTimeout: 30_000 });
beforeEach(resetDb);

const TWO_DAYS = T0 + 48 * HOUR;

describe("the first lookup", () => {
  it("is one detailed lookup by id when a Launch's target time is first known to the hour", async () => {
    const ll2 = fakeLl2();
    ll2.show(launch(TWO_DAYS, { precision: "Day" }));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 2 * HOUR);
    expect(ll2.lookups).toEqual([]);

    ll2.show(launch(TWO_DAYS, { precision: "Hour" }));
    await ll2.runTo(T0 + 4 * HOUR);
    expect(ll2.lookups.map((l) => [l.n, l.mode])).toEqual([[1, "detailed"]]);
  });
});

describe("the first lookup, after an event lookup", () => {
  it("is still owed if the target time was not yet known to the hour", async () => {
    const ll2 = fakeLl2();
    ll2.show(launch(TWO_DAYS, { precision: "Day", webcastLive: true }));
    await ll2.tickAt(T0);
    await ll2.tickAt(T0 + MIN);
    expect(ll2.lookups).toHaveLength(1); // for the webcast

    ll2.show(launch(TWO_DAYS, { precision: "Hour", webcastLive: true }));
    await ll2.runTo(T0 + 3 * HOUR);
    expect(ll2.lookups).toHaveLength(2);
  });
});

describe("lookups before liftoff", () => {
  const liftoff = T0 + 48 * HOUR;

  it("are made about 24 hours and about 1 hour before the target time", async () => {
    const ll2 = fakeLl2();
    ll2.show(launch(liftoff));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);

    await ll2.tickAt(liftoff - 24 * HOUR - 5 * MIN);
    await ll2.runTo(liftoff - 24 * HOUR + 30 * MIN);
    await ll2.tickAt(liftoff - HOUR - 5 * MIN);
    await ll2.runTo(liftoff + 30 * MIN);

    expect(ll2.lookups.map((l) => [l.at, l.mode])).toEqual([
      [T0 + MIN, "detailed"],
      [liftoff - 24 * HOUR, "detailed"],
      [liftoff - HOUR, "detailed"],
    ]);
  });

  it("are not made for a time already past when the target time moves", async () => {
    const ll2 = fakeLl2();
    ll2.show(launch(liftoff));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);

    // Brought forward to 10 hours from now: the 24-hour mark has already gone by.
    const sooner = T0 + 11 * HOUR;
    ll2.show(launch(sooner));
    await ll2.tickAt(T0 + HOUR);
    await ll2.runTo(sooner);

    expect(ll2.lookups.map((l) => l.at)).toEqual([T0 + MIN, sooner - HOUR]);
  });

  it("are made once for each target time value", async () => {
    const ll2 = fakeLl2();
    const [first, second] = [T0 + 30 * HOUR, T0 + 32 * HOUR];
    ll2.show(launch(first));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);
    await ll2.tickAt(first - 24 * HOUR - 5 * MIN); // the 24-hour lookup for the first value
    await ll2.runTo(first - 24 * HOUR + 5 * MIN);

    ll2.show(launch(second));
    await ll2.tickAt(first - 24 * HOUR + HOUR); // the hourly incremental poll picks up the move
    await ll2.runTo(second - 24 * HOUR + 30 * MIN);

    expect(ll2.lookups.map((l) => l.at)).toEqual([T0 + MIN, first - 24 * HOUR, second - 24 * HOUR]);
  });

  it("follow a move that the lookup itself is the first to show", async () => {
    const ll2 = fakeLl2();
    const [first, second] = [T0 + 30 * HOUR, T0 + 31 * HOUR];
    ll2.show(launch(first));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);
    await ll2.tickAt(first - 24 * HOUR - 5 * MIN);
    ll2.show(launch(second)); // the next incremental poll is an hour away
    await ll2.runTo(second - 24 * HOUR + 30 * MIN);

    expect(ll2.lookups.map((l) => l.at)).toEqual([T0 + MIN, first - 24 * HOUR, second - 24 * HOUR]);
  });
});

describe("lookups on webcast events", () => {
  // Far enough out that no milestone falls inside these hours.
  const liftoff = T0 + 48 * HOUR;

  /** A Launch first seen at T0 and given its first lookup. */
  async function looked() {
    const ll2 = fakeLl2();
    ll2.show(launch(liftoff));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);
    expect(ll2.lookups).toHaveLength(1);
    return ll2;
  }

  it("are one when webcast_live turns true and one when it turns false", async () => {
    const ll2 = await looked();

    ll2.show(launch(liftoff, { webcastLive: true }));
    await ll2.runTo(T0 + 3 * HOUR); // hourly polls keep reporting it live
    expect(ll2.lookups).toHaveLength(2);

    ll2.show(launch(liftoff));
    await ll2.runTo(T0 + 5 * HOUR);
    expect(ll2.lookups.map((l) => l.mode)).toEqual(["detailed", "detailed", "detailed"]);
  });

  it("are one when the Launch reaches an outcome", async () => {
    const ll2 = await looked();
    ll2.show(launch(liftoff, { status: "success" }));
    await ll2.runTo(T0 + 3 * HOUR);
    expect(ll2.lookups).toHaveLength(2);
  });

  it("are one, not two, when the outcome arrives as webcast_live turns false", async () => {
    const ll2 = await looked();
    ll2.show(launch(liftoff, { webcastLive: true }));
    await ll2.runTo(T0 + 3 * HOUR);
    ll2.show(launch(liftoff, { status: "success" }));
    await ll2.runTo(T0 + 5 * HOUR);
    expect(ll2.lookups).toHaveLength(3);
  });

  it("are made for an outcome found only after the Launch has left LL2's upcoming feed", async () => {
    const soon = T0 + 5 * HOUR;
    const ll2 = fakeLl2();
    ll2.show(launch(soon));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);

    ll2.show();
    ll2.showById(launch(soon, { status: "success" }));
    await ll2.tickAt(T0 + 6 * HOUR); // the sweep misses it
    await ll2.runTo(T0 + 6 * HOUR + 10 * MIN);

    // The first lookup, the lookup of the missing Launch, then one for its Streams.
    expect(ll2.lookups.map((l) => l.mode)).toEqual(["detailed", "normal", "detailed"]);
  });
});

describe("a lookup that fails", () => {
  const liftoff = T0 + 48 * HOUR;

  it("is tried again after backing off, when LL2 throttles", async () => {
    const ll2 = fakeLl2();
    ll2.answerLookups(() => new Response("slow down", { status: 429, headers: { "Retry-After": "600" } }));
    ll2.show(launch(liftoff));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);
    ll2.answerLookups();
    await ll2.runTo(T0 + 40 * MIN);

    expect(ll2.lookups.map((l) => l.at)).toEqual([T0 + MIN, T0 + 11 * MIN]);
  });

  it("is not repeated when LL2 refuses that one request, and the others carry on", async () => {
    const ll2 = fakeLl2();
    ll2.answerLookups((n) => (n === 1 ? new Response("bad request", { status: 400 }) : undefined));
    ll2.show(launch(liftoff), launch(liftoff + HOUR, { n: 2 }));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 30 * MIN);

    expect(ll2.lookups.map((l) => l.n)).toEqual([1, 2]);
    expect((await getPollState(db)).backoffUntil).toBeNull();
  });
});

describe("a Stream lookup", () => {
  it("leaves an overdue Launch, whose target time has passed with no outcome, in the upcoming list", async () => {
    const liftoff = T0 + 2 * HOUR;
    const ll2 = fakeLl2();
    ll2.show(launch(liftoff, { webcastLive: true }));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 5 * MIN);

    await ll2.tickAt(liftoff + HOUR);
    ll2.show(launch(liftoff)); // the webcast ends, with no liftoff reported
    await ll2.runTo(liftoff + HOUR + 10 * MIN);
    expect(ll2.lookups.at(-1)!.at).toBeGreaterThan(liftoff + HOUR);

    expect((await read("/launches")).launches).toHaveLength(1);
  });
});

/** The largest number of calls in any 60-minute window. */
const maxPerHour = (calls: { at: number }[]) =>
  Math.max(0, ...calls.map((c) => calls.filter((o) => o.at > c.at - HOUR && o.at <= c.at).length));

describe("the call budget", () => {
  const farOff = (count: number) => Array.from({ length: count }, (_, i) => launch(T0 + (48 + i) * HOUR, { n: i + 1 }));

  it("spreads first lookups over spare budget, without delaying a sweep", async () => {
    const ll2 = fakeLl2();
    ll2.show(...farOff(20));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 6 * HOUR + 5 * MIN);

    expect(maxPerHour(ll2.calls)).toBeLessThanOrEqual(15);
    expect(ll2.lookups.map((l) => l.n).sort((a, b) => a - b)).toEqual(Array.from({ length: 20 }, (_, i) => i + 1));
    expect(ll2.lookups.filter((l) => l.at < T0 + HOUR).length).toBeLessThan(12); // some had to wait
    expect(ll2.calls.filter((c) => c.kind === "sweep").map((c) => c.at)).toEqual([T0, T0 + 6 * HOUR]);
  });

  it("still makes a first lookup when the budget is small", async () => {
    const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "4" });
    ll2.show(...farOff(1));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 3 * HOUR);
    expect(ll2.lookups).toHaveLength(1);
  });

  it("gives the last spare call to a lookup with a deadline, ahead of a sweep", async () => {
    // Two calls an hour: the hourly incremental poll and one other. The 24-hour lookup and the
    // six-hourly sweep fall due together.
    const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "2" });
    ll2.show(launch(T0 + 30 * HOUR));
    await ll2.tickAt(T0);
    await ll2.runTo(T0 + 7 * HOUR + 5 * MIN);

    expect(ll2.lookups.map((l) => l.at)).toContain(T0 + 6 * HOUR);
    const sweeps = ll2.calls.filter((c) => c.kind === "sweep").map((c) => c.at);
    expect(sweeps).toEqual([T0, T0 + 7 * HOUR]);
    expect(maxPerHour(ll2.calls)).toBeLessThanOrEqual(2);
  });
});
