// Poller planning, wake calculation, Stream lookup scheduling, and recent-Launch ageing (#4, #7, #47, #59, #220).
// Operates on a single TickSnapshot loaded once by state.ts so current-tick planning and next-wake
// calculation stay in lockstep under the exact same rules.

import { eventsWake } from "../events/poll";
import { FINAL_STATUS_IDS, recentLaunchScope } from "../launch-queries";
import { classifyPrecision } from "./precision";
import type { Settings } from "./settings";
import { loadTickSnapshot, setPollState, type TickSnapshot } from "./state";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const iso = (ms: number) => new Date(ms).toISOString();
const ms = (s: string | null) => (s === null ? null : Date.parse(s));

// ---------------------------------------------------------------------------
// Call budget & cadence
// ---------------------------------------------------------------------------

export type CallKind = "incremental" | "sweep" | "lookup";
export interface CallRecord {
  at: number;
  kind: CallKind;
}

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

export function budgetFor(input: Pick<PlanInput, "settings" | "hot" | "calls">): CallBudget {
  const interval = incrementalInterval(input.hot, input.settings);
  return new CallBudget(input.settings.callsPerHour, incrementalPerHour(interval), input.calls);
}

// ---------------------------------------------------------------------------
// Stream lookup scheduling (#7, ADR-0006)
// ---------------------------------------------------------------------------

/** The lookups made before liftoff: about 24 hours and about 1 hour ahead (settings). */
export type Milestone = "early" | "late";

/** What the poller remembers about a Launch's Stream lookups. */
export interface StreamLookupState {
  /** The hour-or-better target time lookups follow; null while the target is coarser. */
  targetTime: string | null;
  /** When we first saw that target time. */
  targetSince: string | null;
  /** The lookup made when the target time was first known to the hour has happened. */
  firstDone: boolean;
  /** Milestones already looked up for this target time. */
  done: Milestone[];
  /** `webcast_live` and whether there is an outcome, as last observed. */
  webcastLive: boolean;
  ended: boolean;
  /** `webcast_live` changed or an outcome arrived, and its lookup has not been made. */
  eventPending: boolean;
  /**
   * `webcast_live` turned on and the "stream live" push has not gone out. It waits for a lookup that
   * stores a live Stream, so the phone finds one when it reads the Launch (#19, docs/push.md).
   */
  livePushOwed: boolean;
}

export interface ObservedLaunch {
  targetTime: string | null;
  targetTimePrecision: string | null;
  statusSourceId: string | null;
  webcastLive: number | null;
}

/**
 * The state after a poll at `seenAt` shows a Launch, given the state before (undefined the first
 * time it is seen). Returns `state` itself when nothing changed.
 */
export function observeLaunch(state: StreamLookupState | undefined, launch: ObservedLaunch, seenAt: string): StreamLookupState {
  const hourKnown = classifyPrecision(launch.targetTimePrecision) === "hour-or-better";
  const targetTime = hourKnown ? launch.targetTime : null;
  const webcastLive = launch.webcastLive === null ? (state?.webcastLive ?? false) : launch.webcastLive === 1;
  const ended = FINAL_STATUS_IDS.has(launch.statusSourceId ?? "");
  const moved = !state || targetTime !== state.targetTime;
  // An outcome already there when a Launch is first seen is not news.
  const event = webcastLive !== (state?.webcastLive ?? false) || (state !== undefined && ended && !state.ended);
  // Owed from the poll that sees the webcast turn on (a Launch first seen already live is not news), and
  // dropped when it turns off: nothing is left to announce.
  const turnedOn = state !== undefined && !state.webcastLive && webcastLive;
  const livePushOwed = webcastLive && (turnedOn || (state?.livePushOwed ?? false));
  if (!moved && !event && ended === state.ended) return state;
  return {
    firstDone: state?.firstDone ?? false,
    targetTime,
    targetSince: targetTime === null ? null : moved ? seenAt : state.targetSince,
    done: moved ? [] : state.done,
    webcastLive,
    ended,
    eventPending: event || (state?.eventPending ?? false),
    livePushOwed,
  };
}

export interface LookupCandidate {
  launchId: number;
  sourceId: string;
  /** Still upcoming and in the window. An event is looked up even once a Launch is neither. */
  active: boolean;
  state: StreamLookupState;
}
export interface DueLookup extends LookupCandidate {
  /** The milestones this lookup settles. */
  milestones: Milestone[];
}

/**
 * The milestones due at `now`: reached, and before liftoff. One whose time had already passed
 * when the target time was first seen never comes due.
 */
function milestonesDue(state: StreamLookupState, now: number, settings: Settings): Milestone[] {
  if (state.targetTime === null || state.targetSince === null) return [];
  const target = Date.parse(state.targetTime);
  const since = Date.parse(state.targetSince);
  const offsets: [Milestone, number][] = [
    ["early", settings.streamEarlyLookupMinutes],
    ["late", settings.streamLateLookupMinutes],
  ];
  return offsets
    .filter(([name, minutes]) => {
      const at = target - minutes * MINUTE;
      return !state.done.includes(name) && at >= since && now >= at && now < target;
    })
    .map(([name]) => name);
}

/**
 * The lookups due now, one per Launch. `urgent` ones have a deadline or answer an event. `spare`
 * ones wait for budget nothing else wants: the one made when a target time is first known to the hour.
 */
export function dueLookups(candidates: LookupCandidate[], now: number, settings: Settings): { urgent: DueLookup[]; spare: DueLookup[] } {
  const urgent: DueLookup[] = [];
  const spare: DueLookup[] = [];
  for (const c of candidates) {
    const milestones = c.active ? milestonesDue(c.state, now, settings) : [];
    if (milestones.length || c.state.eventPending) urgent.push({ ...c, milestones });
    else if (c.active && !c.state.firstDone && c.state.targetTime !== null) spare.push({ ...c, milestones });
  }
  return { urgent, spare };
}

// ---------------------------------------------------------------------------
// Tick planning & next-wake calculation (#4, #59)
// ---------------------------------------------------------------------------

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

function wakeInputFromSnapshot(snapshot: TickSnapshot, now: number, settings: Settings): WakeInput {
  const { state } = snapshot;
  return {
    now,
    settings,
    lastIncrementalAttemptAt: ms(state.lastIncrementalAttemptAt),
    lastSweepAt: ms(state.lastSweepAt),
    hasCursor: state.cursorBase !== null,
    backoffUntil: ms(state.backoffUntil),
    pendingLookups: snapshot.pendingLookups,
    sweepPagesEstimate: state.sweepPages,
    calls: snapshot.calls,
    launches: snapshot.launches,
    candidates: snapshot.candidates,
  };
}

function evaluateAt(input: WakeInput, at: number) {
  const hot = isHot(input.launches, at, input.settings);
  const due = dueLookups(input.candidates, at, input.settings);
  const plan = planTick({
    now: at,
    settings: input.settings,
    hot,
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
  return { hot, due, plan };
}

/** Plan the current tick directly from a loaded TickSnapshot, along with its cadence, due lookups and call budget. */
export function planFromSnapshot(snapshot: TickSnapshot, now: number, settings: Settings) {
  const input = wakeInputFromSnapshot(snapshot, now, settings);
  const { hot, due, plan } = evaluateAt(input, now);
  return { hot, due, plan, budget: budgetFor({ settings, hot, calls: snapshot.calls }) };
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
    const { plan } = evaluateAt(input, t);
    if (plan.incremental || plan.urgent > 0 || plan.lookups > 0 || plan.sweep || plan.spare > 0) return t;
  }
  return now + settings.idleIntervalMinutes * MINUTE;
}

// ---------------------------------------------------------------------------
// Ageing of Recent Launches & persisting the next wake time (#47, #59)
// ---------------------------------------------------------------------------

export interface RecentAgeing {
  /** How many recent Launches crossed the horizon since [checkedAt]. */
  crossed: number;
  /** When the next one still inside will cross it, or null when there is none. */
  nextLeavesAt: number | null;
}

/**
 * Looks at the recent Launches at [now], given when this was last looked at. One query. A Launch crosses the
 * horizon when `target time + horizon` falls in (checkedAt, now].
 */
export async function recentAgeing(db: D1Database, now: number, checkedAt: number | null, horizonHours: number): Promise<RecentAgeing> {
  const horizon = horizonHours * HOUR;
  const nowCut = iso(now - horizon);
  const prevCut = iso((checkedAt ?? now) - horizon);
  const scope = recentLaunchScope(prevCut);
  const row = await db
    .prepare(
      `SELECT SUM(CASE WHEN t.target_time <= ? THEN 1 ELSE 0 END) AS crossed,
              MIN(CASE WHEN t.target_time > ? THEN t.target_time END) AS next
       FROM launch t WHERE t.id IN (${scope.sql})`,
    )
    .bind(nowCut, nowCut, ...scope.binds)
    .first<{ crossed: number | null; next: string | null }>();
  return { crossed: row?.crossed ?? 0, nextLeavesAt: row?.next ? Date.parse(row.next) + horizon : null };
}

/** Says the stored copies of the read API are out of date. */
export async function bumpReadVersion(db: D1Database): Promise<void> {
  await db.prepare("UPDATE read_state SET version = version + 1 WHERE id = 1").run();
}

/**
 * Worst-case D1 queries `storeNextDue` makes (used by `poller.ts` to stay inside the Free plan's
 * 50-query invocation limit). Kept beside `storeNextDue` so the count stays exact as queries change.
 */
export function storeNextDueMaxQueries(settings: Settings, { reloadSnapshot }: { reloadSnapshot: boolean }): number {
  const snapshotQueries = reloadSnapshot ? 5 : 0; // poll_state, poll_call, upcomingLaunches, streamLookupCandidates, countPendingLookups
  const recentQueries = 1; // recentAgeing
  const eventsQueries = settings.eventsPolling ? 1 : 0; // held event rows
  const bumpQueries = 1; // at most one bumpReadVersion if any Launch or Event aged out
  const saveStateQueries = settings.eventsPolling ? 3 : 2; // next_due_at, recent_checked_at[, events_checked_at]
  return snapshotQueries + recentQueries + eventsQueries + bumpQueries + saveStateQueries;
}

/**
 * Work out, from the state this tick leaves, when the next tick that can do anything is due,
 * and bump the read version once if any Launch or Event has aged out since the last check.
 * Pass `existingSnapshot` when nothing in this tick modified stored Launch/poll state.
 */
export async function storeNextDue(
  db: D1Database,
  settings: Settings,
  now: number,
  existingSnapshot?: TickSnapshot,
): Promise<void> {
  const snapshot = existingSnapshot ?? (await loadTickSnapshot(db, now, { pruneCalls: false }));
  const wake = nextDueAt(wakeInputFromSnapshot(snapshot, now, settings));

  // A flown or scrubbed Launch that has aged out of the list since the last look makes the stored copies out of
  // date, once. The next one to age out is a time to wake at, so an otherwise idle poller does not sleep past it.
  const ageing = await recentAgeing(db, now, ms(snapshot.state.recentCheckedAt), settings.recentHorizonHours);
  const nextLeaves = ageing.nextLeavesAt !== null && ageing.nextLeavesAt > now ? Math.max(ageing.nextLeavesAt, now + MINUTE) : null;

  // Events (#28): their next fetch, the moment one becomes hot, and the moment one leaves the list.
  const events = await eventsWake(db, now, settings, snapshot.state);

  if (ageing.crossed > 0 || (events?.crossed ?? 0) > 0) await bumpReadVersion(db);

  const wakes = [wake, nextLeaves, events?.wakeAt ?? null].filter((t): t is number => t !== null);
  await setPollState(db, {
    nextDueAt: iso(Math.min(...wakes)),
    recentCheckedAt: iso(now),
    ...(events ? { eventsCheckedAt: iso(now) } : {}),
  });
}
