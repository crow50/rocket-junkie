import { describe, expect, it } from "vitest";
import { nextDueAt, type WakeInput } from "../src/ll2/planner";
import { parseSettings } from "../src/ll2/settings";

// Issue #59, task 3: when a quiet tick can next find something to do, from the same planning rules
// a tick uses, so a tick that is not yet due can stop after reading one row.

const settings = parseSettings({ APP_NAME: "RJ", CONTACT_URL: "https://example.org" });
const MIN = 60_000;
const T0 = Date.parse("2026-12-10T00:00:00Z");

const quiet = (over: Partial<WakeInput> = {}): WakeInput => ({
  now: T0,
  settings,
  lastIncrementalAttemptAt: T0,
  lastSweepAt: T0,
  hasCursor: true,
  backoffUntil: null,
  pendingLookups: 0,
  sweepPagesEstimate: 1,
  calls: [],
  launches: [],
  candidates: [],
  ...over,
});
const launch = (minutesAhead: number) => ({
  targetTime: new Date(T0 + minutesAhead * MIN).toISOString(),
  targetTimePrecision: "Minute",
  statusSourceId: "1",
  upcoming: true,
});

describe("the next time anything is due", () => {
  it("is the next idle incremental poll when nothing else is coming", () => {
    expect(nextDueAt(quiet())).toBe(T0 + settings.idleIntervalMinutes * MIN);
  });

  it("is the sweep when that comes before the next incremental poll", () => {
    const input = quiet({ lastSweepAt: T0 - settings.sweepIntervalMinutes * MIN + 10 * MIN });
    expect(nextDueAt(input)).toBe(T0 + 10 * MIN);
  });

  it("is when a Launch's target comes within the hot lead, because polls then speed up", () => {
    // Target 130 minutes out, lead 120: hot from T0 + 10, and the last poll was at T0.
    const due = nextDueAt(quiet({ launches: [launch(130)] }));
    expect(due).toBe(T0 + 10 * MIN);
  });

  it("is the next minute while something is due now and waiting", () => {
    expect(nextDueAt(quiet({ pendingLookups: 1 }))).toBe(T0 + MIN);
  });

  it("is not before a backoff ends", () => {
    const due = nextDueAt(quiet({ lastIncrementalAttemptAt: T0 - 3 * 60 * MIN, backoffUntil: T0 + 25 * MIN }));
    expect(due).toBe(T0 + 25 * MIN);
  });

  it("is a Stream lookup's milestone, when that comes first", () => {
    const target = T0 + (settings.streamEarlyLookupMinutes + 30) * MIN;
    const candidate = {
      launchId: 1,
      sourceId: "s",
      active: true,
      state: {
        targetTime: new Date(target).toISOString(),
        targetSince: new Date(T0 - MIN).toISOString(),
        firstDone: true,
        done: [],
        webcastLive: false,
        ended: false,
        eventPending: false,
        livePushOwed: false,
      },
    };
    // Early milestone: 24 h before the target, 30 minutes from now; the idle poll is an hour away.
    expect(nextDueAt(quiet({ candidates: [candidate] }))).toBe(T0 + 30 * MIN);
  });

  it("waits for the budget to free up when it is what stands in the way", () => {
    const calls = Array.from({ length: settings.callsPerHour }, (_, i) => ({ at: T0 - 40 * MIN + i, kind: "incremental" as const }));
    const due = nextDueAt(quiet({ lastIncrementalAttemptAt: T0 - 3 * 60 * MIN, calls }));
    // Every call was 40 minutes ago, so the budget is free again an hour after the first of them.
    expect(due).toBeGreaterThan(T0 + 19 * MIN);
    expect(due).toBeLessThanOrEqual(T0 + 21 * MIN);
  });
});
