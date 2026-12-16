import { beforeEach, describe, expect, it } from "vitest";
import { db, fakeLl2, HOUR, launch, MIN, resetDb, T0 } from "./support/fake-ll2";

// Issue #59, tasks 3 and 4: a tick that finds nothing due costs next to nothing in D1 and changes
// nothing about what the poller does, and a poll that finds LL2 unchanged writes nothing the read
// API reads.

beforeEach(resetDb);
const LONG = 60_000;

/** Launches that set the schedule going: one hot soon, one with a Stream milestone, one far off. */
function world() {
  const ll2 = fakeLl2({ LL2_CALLS_PER_HOUR: "60" });
  ll2.show(launch(T0 + 150 * MIN, { n: 1 }), launch(T0 + 26 * HOUR, { n: 2 }), launch(T0 + 40 * HOUR, { n: 3 }));
  return ll2;
}

async function run(ll2: ReturnType<typeof fakeLl2>, until: number, beforeEach?: () => Promise<unknown>) {
  const reports = [];
  for (let t = ll2.now + MIN; t <= until; t += MIN) {
    await beforeEach?.();
    reports.push(await ll2.tickAt(t));
  }
  return reports;
}

describe("a tick with nothing due", () => {
  it("reads at most two rows, writes none and calls nobody", async () => {
    const ll2 = world();
    const reports = await run(ll2, T0 + 3 * HOUR);
    const quiet = reports.filter((r) => r.skipped?.startsWith("nothing due"));

    // Most of three hours of ticks, the first ones aside, find nothing to do.
    expect(quiet.length).toBeGreaterThan(reports.length * 0.6);
    for (const r of quiet) {
      expect(r.d1.rowsRead).toBeLessThanOrEqual(2);
      expect(r.d1.rowsWritten).toBe(0);
    }
  }, LONG);

  it("makes exactly the calls that ticking in full every minute would make", async () => {
    const withFastPath = world();
    await run(withFastPath, T0 + 3 * HOUR);
    const fast = withFastPath.calls.map((c) => ({ ...c }));
    const fastLookups = withFastPath.lookups.map((l) => ({ ...l }));
    expect(fast.length).toBeGreaterThan(5);

    await resetDb();
    const inFull = world();
    await run(inFull, T0 + 3 * HOUR, () => db.prepare("DELETE FROM poll_state WHERE key = 'next_due_at'").run());

    expect(fast).toEqual(inFull.calls);
    expect(fastLookups).toEqual(inFull.lookups);
  }, LONG);

  it("never takes a tick past the Free plan's 50 D1 queries by storing when the next is due", async () => {
    const ll2 = world();
    const busy = (await run(ll2, T0 + 3 * HOUR)).filter((r) => !r.skipped);
    expect(busy.some((r) => r.nextDueStored)).toBe(true);
    // Ticks that ingest a whole window can already pass 50 by themselves; the saving is left out of those.
    for (const r of busy.filter((r) => r.nextDueStored)) expect(r.d1.queries).toBeLessThanOrEqual(50);
    expect(busy.some((r) => !r.nextDueStored && r.d1.queries > 40)).toBe(true);
  }, LONG);

  it("does the work when it comes due", async () => {
    const ll2 = world();
    const reports = await run(ll2, T0 + 3 * HOUR);
    expect(reports.some((r) => r.incremental === "ok")).toBe(true);
    expect(reports.some((r) => r.sweep === "ok")).toBe(true);
    expect(reports.some((r) => r.streamLookupsDone > 0)).toBe(true);
  }, LONG);
});

describe("a poll that finds LL2 unchanged", () => {
  it("writes nothing the read API reads, though the data is as of later", async () => {
    const ll2 = world();
    await run(ll2, T0 + 20 * MIN);
    const read = () => db.prepare("SELECT version, data_as_of FROM read_state WHERE id = 1").first<{ version: number; data_as_of: string }>();
    const before = (await read())!;

    // Launch 1 is within two hours of its target from T0 + 30: polls come every five minutes.
    const reports = await run(ll2, T0 + 50 * MIN);
    expect(reports.filter((r) => r.incremental === "ok").length).toBeGreaterThanOrEqual(3);

    const after = (await read())!;
    expect(after.version).toBe(before.version);
    expect(Date.parse(after.data_as_of)).toBeGreaterThan(Date.parse(before.data_as_of));
  }, LONG);
});
