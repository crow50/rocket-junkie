// Ageing of the Recent part of the list (#47). The read API serves stored copies, which do not change with
// the clock, so a Launch that crosses the horizon with nothing else changing would stay in the list until the
// next change. The poller knows when one does: it wakes at that moment and bumps the read version, once.

import { recentScope } from "../api/launches";

const HOUR = 3_600_000;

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
  const nowCut = new Date(now - horizon).toISOString();
  const prevCut = new Date((checkedAt ?? now) - horizon).toISOString();
  const scope = recentScope(prevCut);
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
