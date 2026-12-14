// Deciding what the poller does on a tick: cadence, call budget and priorities (issue #4, ADR-0005).
// Pure functions of an injected clock and stored state, so behaviour is tested deterministically.

import { classifyPrecision } from "./precision";
import type { Settings } from "./settings";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;

export type CallKind = "incremental" | "sweep" | "lookup";
export interface CallRecord {
  at: number;
  kind: CallKind;
}

/**
 * LL2 status ids that mean a try has a final outcome (Success, Failure, Partial Failure, Payload
 * Deployed). Used only to decide cadence and the result of a lookup, never for display: statuses are
 * stored as given and mapped to app categories when read.
 */
export const FINAL_STATUS_IDS = new Set(["3", "4", "7", "9"]);

/** Incremental polls expected in an hour at the current cadence. */
export function incrementalPerHour(intervalMinutes: number): number {
  return Math.ceil(60 / intervalMinutes);
}

/**
 * A sliding 60-minute budget of our own calls. Incremental polls may use the whole budget; sweeps
 * and lookups share only what is left after reserving the incremental polls the current cadence
 * needs. So when the budget runs short, sweeps and lookups give way and incremental polls slow last.
 */
export class CallBudget {
  readonly #calls: CallRecord[];
  constructor(
    readonly callsPerHour: number,
    readonly incrementalReserve: number,
    calls: CallRecord[],
  ) {
    this.#calls = [...calls];
  }

  #inWindow(now: number): CallRecord[] {
    return this.#calls.filter((c) => c.at > now - HOUR && c.at <= now);
  }
  used(now: number): number {
    return this.#inWindow(now).length;
  }
  /** What sweeps and lookups may use between them in any hour. */
  get shared(): number {
    return Math.max(0, this.callsPerHour - this.incrementalReserve);
  }
  /** Calls left in the window for `kind`. */
  available(kind: CallKind, now: number): number {
    const calls = this.#inWindow(now);
    const remaining = this.callsPerHour - calls.length;
    if (kind === "incremental") return Math.max(0, remaining);
    const otherUsed = calls.filter((c) => c.kind !== "incremental").length;
    return Math.max(0, Math.min(remaining, this.shared - otherUsed));
  }
  canSpend(kind: CallKind, now: number, n = 1): boolean {
    return this.available(kind, now) >= n;
  }
  record(kind: CallKind, now: number): void {
    this.#calls.push({ at: now, kind });
  }
}

export interface HeldLaunch {
  targetTime: string | null;
  targetTimePrecision: string | null;
  statusSourceId: string | null;
  upcoming: boolean;
}

/**
 * Hot while any upcoming Launch with an hour-or-better target is within the lead time of it, or
 * past it with no final outcome. A coarser target is a placeholder and never counts as a moment.
 */
export function isHot(launches: HeldLaunch[], now: number, settings: Settings): boolean {
  return launches.some((l) => {
    if (!l.upcoming || !l.targetTime) return false;
    if (classifyPrecision(l.targetTimePrecision) !== "hour-or-better") return false;
    const target = Date.parse(l.targetTime);
    if (Number.isNaN(target)) return false;
    if (target >= now) return target - now <= settings.hotLeadMinutes * MINUTE;
    return !FINAL_STATUS_IDS.has(l.statusSourceId ?? "");
  });
}

export function incrementalInterval(hot: boolean, settings: Settings): number {
  return hot ? settings.hotIntervalMinutes : settings.idleIntervalMinutes;
}

export interface PlanInput {
  now: number;
  settings: Settings;
  hot: boolean;
  lastIncrementalAttemptAt: number | null;
  lastSweepAt: number | null;
  hasCursor: boolean;
  backoffUntil: number | null;
  pendingLookups: number;
  /** Pages the last complete sweep took; a sweep starts only if that many calls fit. */
  sweepPagesEstimate: number;
  /** Lookups with a deadline (#7): ahead of lookups of missing Launches and of sweeps. */
  urgentLookups: number;
  /** Lookups that wait for budget nothing else wants (#7). */
  spareLookups: number;
  calls: CallRecord[];
}
export interface Plan {
  incremental: boolean;
  urgent: number;
  lookups: number;
  sweep: boolean;
  spare: number;
}

export function budgetFor(input: Pick<PlanInput, "settings" | "hot" | "calls">): CallBudget {
  const interval = incrementalInterval(input.hot, input.settings);
  return new CallBudget(input.settings.callsPerHour, incrementalPerHour(interval), input.calls);
}

/** Calls a spare lookup leaves free, beyond a sweep's pages, for lookups that have a deadline. */
const SPARE_HEADROOM = 2;

/**
 * What is due on this tick and fits the budget, in priority order: incremental, urgent lookups,
 * lookups of missing Launches, sweep, spare lookups.
 */
export function planTick(input: PlanInput): Plan {
  const { now, settings } = input;
  const none: Plan = { incremental: false, urgent: 0, lookups: 0, sweep: false, spare: 0 };
  if (input.backoffUntil !== null && now < input.backoffUntil) return none;

  const budget = budgetFor(input);
  const interval = incrementalInterval(input.hot, settings);
  const incrementalDue =
    input.hasCursor &&
    (input.lastIncrementalAttemptAt === null || now - input.lastIncrementalAttemptAt >= interval * MINUTE);
  const sweepDue = input.lastSweepAt === null || now - input.lastSweepAt >= settings.sweepIntervalMinutes * MINUTE;

  const plan = { ...none };
  if (incrementalDue && budget.canSpend("incremental", now)) {
    plan.incremental = true;
    budget.record("incremental", now);
  }
  plan.urgent = Math.min(input.urgentLookups, budget.available("lookup", now));
  for (let i = 0; i < plan.urgent; i++) budget.record("lookup", now);
  plan.lookups = Math.min(input.pendingLookups, budget.available("lookup", now));
  for (let i = 0; i < plan.lookups; i++) budget.record("lookup", now);
  const sweepPages = Math.max(1, input.sweepPagesEstimate);
  plan.sweep = sweepDue && budget.canSpend("sweep", now, sweepPages);
  if (plan.sweep) for (let i = 0; i < sweepPages; i++) budget.record("sweep", now);
  // Never so much headroom that a small budget leaves spare lookups no call at all.
  const headroom = Math.max(0, Math.min(sweepPages + SPARE_HEADROOM, budget.shared - 1));
  const free = budget.available("lookup", now) - headroom;
  plan.spare = Math.max(0, Math.min(input.spareLookups, free));
  return plan;
}
