// When the poller can next have something to do (issue #59). The cron fires every minute, and most
// ticks find nothing due. Reading everything to learn that costs D1 rows on every tick, so a tick that
// does work stores the time at which it expects the next one to, and a tick before that time stops
// after reading it. The time comes from the same rules a tick plans by (`planTick`): this asks them
// when they would next plan anything, on the stored state as it is now. Polls, not the clock, change
// that state, so it holds until the next tick that does work.

import { isHot, planTick, type CallRecord, type HeldLaunch } from "./schedule";
import type { Settings } from "./settings";
import { dueLookups, type LookupCandidate } from "./stream-lookups";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;

export interface WakeInput {
  now: number;
  settings: Settings;
  lastIncrementalAttemptAt: number | null;
  lastSweepAt: number | null;
  hasCursor: boolean;
  backoffUntil: number | null;
  pendingLookups: number;
  sweepPagesEstimate: number;
  calls: CallRecord[];
  launches: HeldLaunch[];
  candidates: LookupCandidate[];
}

/**
 * The earliest tick time, at least a minute from now, at which `planTick` would plan something,
 * assuming nothing outside a tick changes the stored state. Never later than one idle interval ahead.
 */
export function nextDueAt(input: WakeInput): number {
  const { now, settings } = input;
  const next = now + MINUTE;

  const times = new Set<number>([next]);
  const add = (t: number | null) => {
    if (t !== null && Number.isFinite(t)) times.add(Math.max(t, next));
  };
  add(input.backoffUntil);
  if (input.lastIncrementalAttemptAt !== null) {
    add(input.lastIncrementalAttemptAt + settings.hotIntervalMinutes * MINUTE);
    add(input.lastIncrementalAttemptAt + settings.idleIntervalMinutes * MINUTE);
  }
  if (input.lastSweepAt !== null) add(input.lastSweepAt + settings.sweepIntervalMinutes * MINUTE);
  // Polls speed up when a Launch comes within the hot lead of its target.
  for (const l of input.launches) if (l.targetTime) add(Date.parse(l.targetTime) - settings.hotLeadMinutes * MINUTE);
  for (const { state } of input.candidates) {
    if (state.targetTime === null) continue;
    const target = Date.parse(state.targetTime);
    add(target - settings.streamEarlyLookupMinutes * MINUTE);
    add(target - settings.streamLateLookupMinutes * MINUTE);
  }
  // A call stops counting against the budget an hour after it was made.
  for (const c of input.calls) add(c.at + HOUR);

  for (const t of [...times].sort((a, b) => a - b)) {
    const due = dueLookups(input.candidates, t, settings);
    const plan = planTick({
      now: t,
      settings,
      hot: isHot(input.launches, t, settings),
      lastIncrementalAttemptAt: input.lastIncrementalAttemptAt,
      lastSweepAt: input.lastSweepAt,
      hasCursor: input.hasCursor,
      backoffUntil: input.backoffUntil,
      pendingLookups: input.pendingLookups,
      sweepPagesEstimate: input.sweepPagesEstimate,
      urgentLookups: due.urgent.length,
      spareLookups: due.spare.length,
      calls: input.calls,
    });
    if (plan.incremental || plan.urgent > 0 || plan.lookups > 0 || plan.sweep || plan.spare > 0) return t;
  }
  return now + settings.idleIntervalMinutes * MINUTE;
}
