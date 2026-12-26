// Fetching Events from LL2 inside the poller's tick (issue #28). It shares the tick's call budget (a call here is
// counted as a lookup), its backoff (a throttled or failing LL2 stops the whole tick) and its D1 accounting. Events
// are fetched about hourly when idle and about every five minutes while one is under way or near (an hour-or-better
// date within the hot lead of now, or its webcast live): `events_next_at` says when, so a tick before it does nothing
// here. Two calls make a fetch: the upcoming Events at detailed level, and the most recent ones at normal level, which
// keeps those that have just taken place.

import type { Ll2Client } from "../ll2/client";
import { BudgetExhaustedError } from "../ll2/client";
import { classifyPrecision } from "../ll2/precision";
import type { CallBudget } from "../ll2/schedule";
import type { Settings } from "../ll2/settings";
import { bumpReadVersion } from "../ll2/recent";
import { setPollState, type PollState } from "../ll2/state";
import { validateEvent } from "./shape";
import { storeEvents, type StoreEventsReport } from "./store";

const MINUTE = 60_000;
const iso = (ms: number) => new Date(ms).toISOString();
const ms = (s: string | null) => (s === null ? null : Date.parse(s));
/** How far back, in days, a just-finished Event is still kept. */
export const EVENTS_RECENT_DAYS = 3;

const pageRules = (settings: Settings) => ({ linkTypes: settings.referenceLinkTypes, socialHosts: settings.socialHosts });

export interface EventsReport {
  outcome: "skipped" | "ok" | "budget";
  /** Event changes found by this fetch (#116), merged by the poller and published after the tick's writes. */
  upcoming?: StoreEventsReport;
  previous?: StoreEventsReport;
}

interface Row {
  date: string | null;
  date_precision: string | null;
  webcast_live: number | null;
  duration_seconds: number | null;
}

/** Whether an Event is hot at [now]: an hour-or-better date within the lead of now, or a live webcast. */
export function isHotEvent(r: Row, now: number, settings: Settings): boolean {
  if (r.webcast_live === 1) return true;
  if (r.date === null || classifyPrecision(r.date_precision) !== "hour-or-better") return false;
  return Math.abs(Date.parse(r.date) - now) <= settings.eventsHotLeadMinutes * MINUTE;
}

const heldRows = async (db: D1Database) =>
  (await db.prepare("SELECT date, date_precision, webcast_live, duration_seconds FROM event WHERE in_window = 1").all<Row>()).results;

export async function pollEvents(deps: {
  db: D1Database;
  settings: Settings;
  client: Ll2Client;
  budget: CallBudget;
  now: () => number;
  state: PollState;
}): Promise<EventsReport> {
  const { db, settings, client, budget, state } = deps;
  const now = deps.now();
  const due = ms(state.eventsNextAt);
  if (!settings.eventsPolling || (due !== null && now < due)) return { outcome: "skipped" };

  const windowEnd = iso(now + settings.windowDays * 86_400_000);
  const report: EventsReport = { outcome: "ok" };
  try {
    const upcomingUrl = client.eventsUrl("upcoming", "detailed", windowEnd);
    const upcoming = await client.get(upcomingUrl, "lookup");
    const results = (upcoming.body as { results?: unknown })?.results;
    if (upcoming.status === 200 && Array.isArray(results)) {
      report.upcoming = await storeEvents({
        db, events: results.flatMap((r) => validateEvent(r) ?? []), now: upcoming.receivedAt, sourceUrl: upcomingUrl,
        detailed: true, windowDays: settings.windowDays, recentDays: EVENTS_RECENT_DAYS, pageRules: pageRules(settings),
      });
    }
    // The ones that have just happened, at normal level, if the budget has room for a second call.
    if (budget.canSpend("lookup", deps.now())) {
      const previousUrl = client.eventsUrl("previous", "normal", windowEnd);
      const previous = await client.get(previousUrl, "lookup");
      const past = (previous.body as { results?: unknown })?.results;
      if (previous.status === 200 && Array.isArray(past)) {
        report.previous = await storeEvents({
          db, events: past.flatMap((r) => validateEvent(r) ?? []), now: previous.receivedAt, sourceUrl: previousUrl,
          detailed: false, windowDays: settings.windowDays, recentDays: EVENTS_RECENT_DAYS, pageRules: pageRules(settings),
        });
      }
    }
  } catch (e) {
    // No budget: try again in a little while. Anything else (a throttled or failing LL2) is the tick's backoff.
    if (e instanceof BudgetExhaustedError) {
      await setPollState(db, { eventsNextAt: iso(now + 10 * MINUTE) });
      return { outcome: "budget" };
    }
    throw e;
  }
  const hot = (await heldRows(db)).some((r) => isHotEvent(r, deps.now(), settings));
  const next = deps.now() + (hot ? settings.eventsHotIntervalMinutes : settings.eventsIdleIntervalMinutes) * MINUTE;
  await setPollState(db, { eventsNextAt: iso(next) });
  return report;
}

/**
 * What Events add to when the next tick is due, and the one read-version bump an aged-out Event is owed. Wakes at
 * the next fetch, at the moment an Event becomes hot, and at the moment one leaves the list. [state] is read after
 * the tick's own fetch, so `eventsNextAt` is current.
 */
export async function eventsWake(db: D1Database, now: number, settings: Settings, state: PollState): Promise<number | null> {
  if (!settings.eventsPolling) return null;
  const rows = await heldRows(db);
  const times: number[] = [];
  const next = ms(state.eventsNextAt);
  times.push(next !== null && next > now ? next : now + MINUTE);
  const lead = settings.eventsHotLeadMinutes * MINUTE;
  const recent = settings.eventsRecentHours * 3_600_000;
  const checked = ms(state.eventsCheckedAt) ?? now;
  let crossed = 0;
  for (const r of rows) {
    if (r.date === null) continue;
    const at = Date.parse(r.date);
    if (classifyPrecision(r.date_precision) === "hour-or-better" && at - lead > now) times.push(at - lead);
    const leaves = at + (r.duration_seconds ?? 0) * 1000 + recent;
    if (leaves > now) times.push(leaves);
    else if (leaves > checked) crossed++;
  }
  // A stored copy does not change with the clock: an Event that left the list since the last look makes it out of date, once.
  if (crossed > 0) await bumpReadVersion(db);
  await setPollState(db, { eventsCheckedAt: iso(now) });
  return Math.max(Math.min(...times), now + MINUTE);
}
