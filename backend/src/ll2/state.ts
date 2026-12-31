// The poller's stored state: cursor, freshness timestamps, backoff, the call log and each held
// Launch's in/outside-window and upcoming state. Not provenance: nothing here is asserted by a source.

import { d1Chunks, inPlaceholders, liveLaunchSql, notScrubbedSql } from "../launch-queries";
import type { CallKind, CallRecord, HeldLaunch, LookupCandidate, Milestone, StreamLookupState } from "./planner";

export interface PollState {
  /** Start of the last successful incremental poll (or sweep); the cursor is this minus the overlap. */
  cursorBase: string | null;
  lastIncrementalAttemptAt: string | null;
  /** Freshness: start of the last successful incremental poll. With `lastSweepAt`, backs `dataAsOf` in the read API. */
  lastIncrementalAt: string | null;
  /** Freshness: start of the last successful sweep. With `lastIncrementalAt`, backs `dataAsOf` in the read API. */
  lastSweepAt: string | null;
  backoffUntil: string | null;
  consecutiveFailures: number;
  sweepPages: number;
  /** A time, as ISO text, before which a tick finds nothing to do (see `wake.ts`). */
  nextDueAt: string | null;
  /** #47: when the poller last looked for recent Launches that aged out of the list. */
  recentCheckedAt: string | null;
  /** #28: when the Events were last fetched from LL2 is due again, and when Events that aged out of the list were last looked for. */
  eventsNextAt: string | null;
  eventsCheckedAt: string | null;
}

const KEYS: Record<keyof PollState, string> = {
  cursorBase: "cursor_base",
  lastIncrementalAttemptAt: "last_incremental_attempt_at",
  lastIncrementalAt: "last_incremental_at",
  lastSweepAt: "last_sweep_at",
  backoffUntil: "backoff_until",
  consecutiveFailures: "consecutive_failures",
  sweepPages: "sweep_pages",
  nextDueAt: "next_due_at",
  recentCheckedAt: "recent_checked_at",
  eventsNextAt: "events_next_at",
  eventsCheckedAt: "events_checked_at",
};

export async function getPollState(db: D1Database): Promise<PollState> {
  const { results } = await db.prepare("SELECT key, value FROM poll_state").all<{ key: string; value: string }>();
  const raw = new Map(results.map((r) => [r.key, r.value]));
  const get = (k: keyof PollState) => raw.get(KEYS[k]) ?? null;
  return {
    cursorBase: get("cursorBase"),
    lastIncrementalAttemptAt: get("lastIncrementalAttemptAt"),
    lastIncrementalAt: get("lastIncrementalAt"),
    lastSweepAt: get("lastSweepAt"),
    backoffUntil: get("backoffUntil"),
    consecutiveFailures: Number(get("consecutiveFailures") ?? 0),
    sweepPages: Number(get("sweepPages") ?? 1),
    nextDueAt: get("nextDueAt"),
    recentCheckedAt: get("recentCheckedAt"),
    eventsNextAt: get("eventsNextAt"),
    eventsCheckedAt: get("eventsCheckedAt"),
  };
}

/** When the next tick that can do something is due, as stored by the last tick that did work; null if unknown. */
export async function getNextDueAt(db: D1Database): Promise<number | null> {
  const value = await db.prepare("SELECT value FROM poll_state WHERE key = ?").bind(KEYS.nextDueAt).first<string>("value");
  const at = value === null ? NaN : Date.parse(value);
  return Number.isNaN(at) ? null : at;
}

export async function setPollState(db: D1Database, patch: Partial<PollState>): Promise<void> {
  const stmts = Object.entries(patch).map(([k, v]) =>
    v === null
      ? db.prepare("DELETE FROM poll_state WHERE key = ?").bind(KEYS[k as keyof PollState])
      : db
          .prepare("INSERT INTO poll_state (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")
          .bind(KEYS[k as keyof PollState], String(v)),
  );
  if (stmts.length) await db.batch(stmts);
}

/** Calls in the last two hours (older ones are pruned: the budget window is 60 minutes). */
export async function loadCalls(db: D1Database, now: number, { prune = true } = {}): Promise<CallRecord[]> {
  const cutoff = new Date(now - 2 * 3_600_000).toISOString();
  if (prune) await db.prepare("DELETE FROM poll_call WHERE called_at < ?").bind(cutoff).run();
  const { results } = await db
    .prepare("SELECT called_at, kind FROM poll_call ORDER BY id")
    .all<{ called_at: string; kind: CallKind }>();
  return results.map((r) => ({ at: Date.parse(r.called_at), kind: r.kind }));
}

export async function recordCall(db: D1Database, kind: CallKind, at: number, httpStatus: number | null): Promise<void> {
  await db
    .prepare("INSERT INTO poll_call (called_at, kind, http_status) VALUES (?, ?, ?)")
    .bind(new Date(at).toISOString(), kind, httpStatus)
    .run();
}

export interface LaunchPollState {
  inWindow: boolean;
  upcoming: boolean;
  lookupPending: boolean;
}

/** Upsert; writes nothing when the state is unchanged. */
export async function setLaunchPollState(db: D1Database, launchId: number, s: LaunchPollState): Promise<void> {
  const v = [s.inWindow ? 1 : 0, s.upcoming ? 1 : 0, s.lookupPending ? 1 : 0];
  await db
    .prepare(
      `INSERT INTO launch_poll_state (launch_id, in_window, upcoming, lookup_pending) VALUES (?, ?, ?, ?)
       ON CONFLICT (launch_id) DO UPDATE SET in_window = excluded.in_window, upcoming = excluded.upcoming,
         lookup_pending = excluded.lookup_pending
       WHERE in_window IS NOT excluded.in_window OR upcoming IS NOT excluded.upcoming
         OR lookup_pending IS NOT excluded.lookup_pending`,
    )
    .bind(launchId, ...v)
    .run();
}

/** Poll state for each of the given Launches that has one. */
export async function launchPollStates(db: D1Database, launchIds: number[]): Promise<Map<number, LaunchPollState>> {
  const out = new Map<number, LaunchPollState>();
  for (const chunk of d1Chunks(launchIds)) {
    const { results } = await db
      .prepare(
        `SELECT launch_id, in_window, upcoming, lookup_pending FROM launch_poll_state
         WHERE launch_id IN (${inPlaceholders(chunk.length)})`,
      )
      .bind(...chunk)
      .all<{ launch_id: number; in_window: number; upcoming: number; lookup_pending: number }>();
    for (const r of results) {
      out.set(r.launch_id, { inWindow: r.in_window === 1, upcoming: r.upcoming === 1, lookupPending: r.lookup_pending === 1 });
    }
  }
  return out;
}

export async function getLaunchPollState(db: D1Database, launchId: number): Promise<LaunchPollState | null> {
  const r = await db
    .prepare("SELECT in_window, upcoming, lookup_pending FROM launch_poll_state WHERE launch_id = ?")
    .bind(launchId)
    .first<{ in_window: number; upcoming: number; lookup_pending: number }>();
  return r ? { inWindow: r.in_window === 1, upcoming: r.upcoming === 1, lookupPending: r.lookup_pending === 1 } : null;
}

// The live Launch for each source identifier is the latest one sharing it (ADR-0004).
const LIVE = liveLaunchSql("l");
const NOT_SCRUBBED = notScrubbedSql("l");

/**
 * Live, upcoming Launches, for deciding the cadence. A Scrubbed try still waiting for its next try
 * (#6) is left out: its frozen target time has passed, and it would otherwise keep polling hot.
 */
export async function upcomingLaunches(db: D1Database): Promise<HeldLaunch[]> {
  const { results } = await db
    .prepare(
      `SELECT l.target_time, l.target_time_precision, l.status_source_id FROM launch l
       JOIN launch_poll_state s ON s.launch_id = l.id WHERE s.upcoming = 1 AND ${LIVE} AND ${NOT_SCRUBBED}`,
    )
    .all<{ target_time: string | null; target_time_precision: string | null; status_source_id: string | null }>();
  return results.map((r) => ({
    targetTime: r.target_time,
    targetTimePrecision: r.target_time_precision,
    statusSourceId: r.status_source_id,
    upcoming: true,
  }));
}

/** After a complete sweep: flag live, in-window, upcoming Launches the sweep did not include. */
export async function flagAbsent(db: D1Database, seenSourceIds: Set<string>): Promise<number> {
  const { results } = await db
    .prepare(
      `SELECT l.id, l.source_id FROM launch l JOIN launch_poll_state s ON s.launch_id = l.id
       WHERE s.in_window = 1 AND s.upcoming = 1 AND s.lookup_pending = 0 AND l.source_id IS NOT NULL AND ${LIVE}`,
    )
    .all<{ id: number; source_id: string }>();
  const absent = results.filter((r) => !seenSourceIds.has(r.source_id));
  if (absent.length) {
    await db.batch(
      absent.map((r) => db.prepare("UPDATE launch_poll_state SET lookup_pending = 1 WHERE launch_id = ?").bind(r.id)),
    );
  }
  return absent.length;
}

export async function pendingLookups(db: D1Database, limit: number): Promise<{ launchId: number; sourceId: string }[]> {
  const { results } = await db
    .prepare(
      `SELECT l.id, l.source_id FROM launch l JOIN launch_poll_state s ON s.launch_id = l.id
       WHERE s.lookup_pending = 1 AND l.source_id IS NOT NULL ORDER BY l.id LIMIT ?`,
    )
    .bind(limit)
    .all<{ id: number; source_id: string }>();
  return results.map((r) => ({ launchId: r.id, sourceId: r.source_id }));
}

const LEASE_KEY = "tick_lease_until";

/**
 * Take the tick lease so ticks never overlap (the cron fires every minute and a tick can run
 * longer). Returns false if another tick holds an unexpired lease.
 */
export async function acquireTickLease(db: D1Database, now: number, durationMs: number): Promise<boolean> {
  const result = await db
    .prepare(
      `INSERT INTO poll_state (key, value) VALUES (?, ?)
       ON CONFLICT (key) DO UPDATE SET value = excluded.value WHERE poll_state.value <= ?`,
    )
    .bind(LEASE_KEY, new Date(now + durationMs).toISOString(), new Date(now).toISOString())
    .run();
  return result.meta.changes > 0;
}

export async function releaseTickLease(db: D1Database): Promise<void> {
  await db.prepare("DELETE FROM poll_state WHERE key = ?").bind(LEASE_KEY).run();
}

export async function countPendingLookups(db: D1Database): Promise<number> {
  const r = await db.prepare("SELECT COUNT(*) AS n FROM launch_poll_state WHERE lookup_pending = 1").first<{ n: number }>();
  return r?.n ?? 0;
}

interface StreamLookupRow {
  launch_id: number;
  target_time: string | null;
  target_since: string | null;
  first_done: number;
  early_done: number;
  late_done: number;
  webcast_live: number;
  ended: number;
  event_pending: number;
  live_push_owed: number;
}
const lookupState = (r: StreamLookupRow): StreamLookupState => ({
  targetTime: r.target_time,
  targetSince: r.target_since,
  firstDone: r.first_done === 1,
  done: [...(r.early_done ? (["early"] as const) : []), ...(r.late_done ? (["late"] as const) : [])],
  webcastLive: r.webcast_live === 1,
  ended: r.ended === 1,
  eventPending: r.event_pending === 1,
  livePushOwed: r.live_push_owed === 1,
});

/** The Stream lookup state of each of the given Launches that has one. */
export async function streamLookupStates(db: D1Database, launchIds: number[]): Promise<Map<number, StreamLookupState>> {
  const out = new Map<number, StreamLookupState>();
  for (const chunk of d1Chunks(launchIds)) {
    const { results } = await db
      .prepare(`SELECT * FROM stream_lookup WHERE launch_id IN (${inPlaceholders(chunk.length)})`)
      .bind(...chunk)
      .all<StreamLookupRow>();
    for (const r of results) out.set(r.launch_id, lookupState(r));
  }
  return out;
}

/** Save what a poll showed of a Launch. Which lookups have been made is kept, except as `done` says. */
export async function saveStreamObservation(db: D1Database, launchId: number, s: StreamLookupState): Promise<void> {
  await db
    .prepare(
      `INSERT INTO stream_lookup (launch_id, target_time, target_since, early_done, late_done, webcast_live, ended, event_pending, live_push_owed)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT (launch_id) DO UPDATE SET target_time = excluded.target_time, target_since = excluded.target_since,
         early_done = excluded.early_done, late_done = excluded.late_done, webcast_live = excluded.webcast_live,
         ended = excluded.ended, event_pending = excluded.event_pending, live_push_owed = excluded.live_push_owed`,
    )
    .bind(
      launchId,
      s.targetTime,
      s.targetSince,
      Number(s.done.includes("early")),
      Number(s.done.includes("late")),
      Number(s.webcastLive),
      Number(s.ended),
      Number(s.eventPending),
      Number(s.livePushOwed),
    )
    .run();
}

/**
 * A lookup happened. It settles any event (including one the response itself shows) and, for the
 * target time it was made for, the milestones that were due and the first lookup: the response may
 * have shown the target move. One made before the hour was known leaves the first lookup owed.
 */
export async function markLookupDone(db: D1Database, launchId: number, targetTime: string | null, milestones: Milestone[]): Promise<void> {
  await db.batch([
    db
      .prepare("UPDATE stream_lookup SET first_done = MAX(first_done, ?), event_pending = 0 WHERE launch_id = ?")
      .bind(Number(targetTime !== null), launchId),
    ...milestones.map((m) =>
      db.prepare(`UPDATE stream_lookup SET ${m}_done = 1 WHERE launch_id = ? AND target_time = ?`).bind(launchId, targetTime),
    ),
  ]);
}

/**
 * Live Launches whose Streams we may look up: those still upcoming and in the window, and any with
 * an event to answer. One missing from the last sweep waits for its own lookup, which settles what
 * became of it; a Scrubbed try waiting for its next try has nothing left to look up.
 */
export async function streamLookupCandidates(db: D1Database): Promise<LookupCandidate[]> {
  const { results } = await db
    .prepare(
      `SELECT sl.*, l.source_id, (s.upcoming = 1 AND s.in_window = 1) AS active FROM stream_lookup sl
       JOIN launch l ON l.id = sl.launch_id JOIN launch_poll_state s ON s.launch_id = l.id
       WHERE ((s.upcoming = 1 AND s.in_window = 1) OR sl.event_pending = 1)
         AND s.lookup_pending = 0 AND l.source_id IS NOT NULL AND ${LIVE} AND ${NOT_SCRUBBED}
       ORDER BY l.target_time, l.id`,
    )
    .all<StreamLookupRow & { source_id: string; active: number }>();
  return results.map((r) => ({ launchId: r.launch_id, sourceId: r.source_id, active: r.active === 1, state: lookupState(r) }));
}

/** Everything the planner needs to decide the current tick's plan and the next wake time (#220). */
export interface TickSnapshot {
  state: PollState;
  calls: CallRecord[];
  launches: HeldLaunch[];
  candidates: LookupCandidate[];
  pendingLookups: number;
}

/** Load the poller's planning snapshot in one place so tick planning and wake calculation share the same model. */
export async function loadTickSnapshot(
  db: D1Database,
  now: number,
  options: { pruneCalls?: boolean } = {},
): Promise<TickSnapshot> {
  const state = await getPollState(db);
  const calls = await loadCalls(db, now, { prune: options.pruneCalls ?? true });
  const launches = await upcomingLaunches(db);
  const candidates = await streamLookupCandidates(db);
  const pending = await countPendingLookups(db);
  return { state, calls, launches, candidates, pendingLookups: pending };
}
