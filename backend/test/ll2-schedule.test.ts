import { describe, expect, it } from "vitest";
import { classifyPrecision } from "../src/ll2/precision";
import { CallBudget, isHot, planTick, type PlanInput } from "../src/ll2/schedule";
import { parseSettings } from "../src/ll2/settings";

const settings = parseSettings({ APP_NAME: "RJ", CONTACT_URL: "https://example.org" });
const MIN = 60_000;
const T0 = Date.parse("2026-12-10T00:00:00Z");

const input = (over: Partial<PlanInput> = {}): PlanInput => ({
  now: T0,
  settings,
  hot: false,
  lastIncrementalAttemptAt: T0 - 2 * 60 * MIN,
  lastSweepAt: T0 - 60 * MIN,
  hasCursor: true,
  backoffUntil: null,
  pendingLookups: 0,
  sweepPagesEstimate: 1,
  urgentLookups: 0,
  spareLookups: 0,
  calls: [],
  ...over,
});

describe("precision", () => {
  it("classifies LL2 precision names without collapsing them", () => {
    for (const p of ["Second", "Minute", "Hour"]) expect(classifyPrecision(p)).toBe("hour-or-better");
    for (const p of ["Morning", "Afternoon", "Day", "Week", "Fortnight", "Month"]) expect(classifyPrecision(p)).toBe("month-or-finer");
    for (const p of ["Quarter 1", "Q3", "Half 2", "H1", "Year", "Fiscal Year"]) expect(classifyPrecision(p)).toBe("coarse");
    for (const p of ["Sometime Soon", null, ""]) expect(classifyPrecision(p)).toBe("unrecognised");
  });
});

describe("hot cadence", () => {
  const launch = (minutesAhead: number, over = {}) => ({
    targetTime: new Date(T0 + minutesAhead * MIN).toISOString(),
    targetTimePrecision: "Minute",
    statusSourceId: "1",
    upcoming: true,
    ...over,
  });
  it("is hot within the lead time of an hour-or-better target", () => {
    expect(isHot([launch(119)], T0, settings)).toBe(true);
    expect(isHot([launch(121)], T0, settings)).toBe(false);
  });
  it("is hot past the target until a final outcome is recorded", () => {
    expect(isHot([launch(-30)], T0, settings)).toBe(true);
    expect(isHot([launch(-30, { statusSourceId: "3" })], T0, settings)).toBe(false);
  });
  it("never treats a coarse or day-precision placeholder as a real moment", () => {
    expect(isHot([launch(30, { targetTimePrecision: "Day" })], T0, settings)).toBe(false);
    expect(isHot([launch(30, { targetTimePrecision: "Year" })], T0, settings)).toBe(false);
  });
  it("ignores Launches that are no longer upcoming", () => {
    expect(isHot([launch(30, { upcoming: false })], T0, settings)).toBe(false);
  });
});

describe("planning a tick", () => {
  it("polls incrementally about hourly when idle", () => {
    expect(planTick(input({ lastIncrementalAttemptAt: T0 - 59 * MIN })).incremental).toBe(false);
    expect(planTick(input({ lastIncrementalAttemptAt: T0 - 60 * MIN })).incremental).toBe(true);
  });
  it("polls incrementally about every 5 minutes when hot", () => {
    expect(planTick(input({ hot: true, lastIncrementalAttemptAt: T0 - 4 * MIN })).incremental).toBe(false);
    expect(planTick(input({ hot: true, lastIncrementalAttemptAt: T0 - 5 * MIN })).incremental).toBe(true);
  });
  it("sweeps about every 6 hours, and first of all when there has never been one", () => {
    expect(planTick(input({ lastSweepAt: T0 - 359 * MIN })).sweep).toBe(false);
    expect(planTick(input({ lastSweepAt: T0 - 360 * MIN })).sweep).toBe(true);
    const first = planTick(input({ lastSweepAt: null, hasCursor: false, lastIncrementalAttemptAt: null }));
    expect(first).toMatchObject({ sweep: true, incremental: false });
  });
  it("does nothing while backing off", () => {
    const plan = planTick(input({ backoffUntil: T0 + MIN, lastSweepAt: null, pendingLookups: 3 }));
    expect(plan).toEqual({ incremental: false, urgent: 0, lookups: 0, sweep: false, spare: 0 });
  });
  it("runs pending lookups when budget allows", () => {
    expect(planTick(input({ pendingLookups: 4 })).lookups).toBe(4);
  });

  const calls = (n: number, kind: "incremental" | "sweep" | "lookup") =>
    Array.from({ length: n }, (_, i) => ({ at: T0 - (i + 1) * MIN, kind }));

  it("when budget is short, sweeps give way first, then lookups, then incremental polls", () => {
    const due = { lastSweepAt: T0 - 400 * MIN, pendingLookups: 2, hot: true, lastIncrementalAttemptAt: T0 - 10 * MIN };
    // Hot: 12 incremental polls an hour are reserved, so other calls share the remaining 3.
    expect(planTick(input({ ...due, calls: calls(1, "lookup") }))).toEqual({ incremental: true, urgent: 0, lookups: 2, sweep: false, spare: 0 });
    expect(planTick(input({ ...due, calls: calls(2, "lookup") }))).toEqual({ incremental: true, urgent: 0, lookups: 1, sweep: false, spare: 0 });
    expect(planTick(input({ ...due, calls: calls(3, "lookup") }))).toEqual({ incremental: true, urgent: 0, lookups: 0, sweep: false, spare: 0 });
    expect(planTick(input({ ...due, calls: [...calls(3, "lookup"), ...calls(11, "incremental")] }))).toEqual({
      incremental: true,
      urgent: 0,
      lookups: 0,
      sweep: false,
      spare: 0,
    });
    expect(planTick(input({ ...due, calls: [...calls(3, "lookup"), ...calls(12, "incremental")] }))).toEqual({
      incremental: false,
      urgent: 0,
      lookups: 0,
      sweep: false,
      spare: 0,
    });
  });
  it("sweeps when there is room after lookups", () => {
    const plan = planTick(input({ lastSweepAt: T0 - 400 * MIN, pendingLookups: 2 }));
    expect(plan).toEqual({ incremental: true, urgent: 0, lookups: 2, sweep: true, spare: 0 });
  });
});

describe("call budget", () => {
  it("counts a sliding 60-minute window and never lets it exceed the budget", () => {
    const budget = new CallBudget(3, 1, [
      { at: T0 - 61 * MIN, kind: "sweep" },
      { at: T0 - 30 * MIN, kind: "incremental" },
    ]);
    expect(budget.used(T0)).toBe(1);
    expect(budget.canSpend("incremental", T0)).toBe(true);
    budget.record("incremental", T0);
    budget.record("lookup", T0);
    expect(budget.canSpend("incremental", T0)).toBe(false);
    expect(budget.canSpend("incremental", T0 + 30 * MIN + 1)).toBe(true);
  });
  it("keeps the incremental reserve away from sweeps and lookups", () => {
    const budget = new CallBudget(3, 2, []);
    expect(budget.canSpend("lookup", T0)).toBe(true);
    budget.record("lookup", T0);
    expect(budget.canSpend("sweep", T0)).toBe(false);
    expect(budget.canSpend("incremental", T0)).toBe(true);
  });
});
