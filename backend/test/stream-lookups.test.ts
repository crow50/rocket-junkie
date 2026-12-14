// When the poller fetches a Launch's Streams (#7, ADR-0006), observed through runTick: the lookups
// by id it sends to a fake LL2 under an injected clock. All data is synthetic (see support/fake-ll2).
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fakeLl2, HOUR, launch, MIN, resetDb, T0 } from "./support/fake-ll2";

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
