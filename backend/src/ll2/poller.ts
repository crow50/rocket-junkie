// One tick of the scheduled LL2 poller (issue #4, ADR-0005). The Worker's cron runs a tick every
// minute; the tick decides from the clock, the call budget and stored state what (if anything) is
// due, and runs it in priority order: the incremental poll, then lookups by id, then the sweep.

import { D1Meter, meterD1, type D1Usage } from "../d1-meter";
import { ACTIVITY, noMetrics, type Metrics } from "../metrics";
import { BudgetExhaustedError, Ll2Client, Ll2RequestError, Ll2UnavailableError } from "./client";
import { DEFAULT_NORMALIZERS, emptyCounts, type NormalizeContext, type Normalizer, type PollCounts, type PollOrigin } from "./normalizers";
import { budgetFor, isHot, planTick, type CallBudget, type Plan } from "./schedule";
import type { Settings } from "./settings";
import { validateLaunch, type Ll2Launch } from "./shape";
import { dueLookups } from "./stream-lookups";
import { eventsWake, pollEvents, type EventsReport } from "../events/poll";
import { bumpReadVersion, recentAgeing } from "./recent";
import { nextDueAt } from "./wake";
import { mergeChanges, mergeEventChanges, type Publisher } from "../push/publisher";
import type { EventPushChange } from "../push/message";
import type { ChangeKind } from "../push/changes";
import type { PushChange } from "../push/message";
import {
  acquireTickLease,
  countPendingLookups,
  flagAbsent,
  getLaunchPollState,
  getNextDueAt,
  getPollState,
  loadCalls,
  pendingLookups,
  releaseTickLease,
  setLaunchPollState,
  markLookupDone,
  setPollState,
  streamLookupCandidates,
  upcomingLaunches,
  type PollState,
} from "./state";

const MINUTE = 60_000;
const MAX_BACKOFF = 60 * MINUTE;
/** Longer than any tick should take; a crashed tick's lease expires after this. */
const TICK_LEASE = 10 * MINUTE;
/** D1 queries per Worker invocation on the Free plan, and the queries `storeNextDue` makes. */
const FREE_PLAN_QUERIES = 50;
const NEXT_DUE_QUERIES = 11;

export interface PollerDeps {
  db: D1Database;
  settings: Settings;
  fetch: typeof fetch;
  /** Injected clock, in milliseconds. */
  now: () => number;
  normalizers?: Normalizer[];
  /** Sends the changes a tick found (issue #17). Without one, nothing is sent. */
  publish?: Publisher;
  /** Counts LL2 calls and push results (src/metrics.ts). Without one, nothing is counted. */
  metrics?: Metrics;
  log?: (event: string, data: Record<string, unknown>) => void;
}

/**
 * What a tick's push did. `kinds` says what each message was about, so a log line or a count can tell a
 * "stream live" from a Target time move (never which Launch): a message with several kinds counts once
 * under each, so the kinds add up to more than `sent` + `failed` then.
 */
export interface PushReport {
  detected: number;
  sent: number;
  failed: number;
  kinds: Partial<Record<ChangeKind, { sent: number; failed: number }>>;
}
const noPush = (): PushReport => ({ detected: 0, sent: 0, failed: 0, kinds: {} });

/** `not-run`: planned, but an earlier step stopped the tick first. */
export type Outcome = "ok" | "failed" | "budget" | "skipped" | "not-run";
export interface TickReport {
  /** Set when the tick did nothing because another tick holds the lease. */
  skipped?: string;
  plan: Plan;
  hot: boolean;
  incremental: Outcome;
  sweep: Outcome;
  lookupsDone: number;
  /** Detailed lookups made for a Launch's Streams (#7). */
  streamLookupsDone: number;
  absentFlagged: number;
  counts: PollCounts;
  /** Changes found worth a push, and what became of them (#17). */
  push: PushReport;
  /** The same for Events (#116): changes found, messages sent and failed. Absent when there was nothing to tell. */
  eventPush?: { detected: number; sent: number; failed: number };
  /** The D1 queries and rows the tick used (issue #59). */
  d1: D1Usage;
  /** Whether the tick stored when the next one is due; false leaves the next tick to plan in full. */
  nextDueStored: boolean;
  /** What the Events step did (#28); absent when the tick stopped before it. */
  events?: EventsReport;
  error?: string;
}

const iso = (ms: number) => new Date(ms).toISOString();
const ms = (s: string | null) => (s === null ? null : Date.parse(s));

interface Run {
  deps: PollerDeps;
  client: Ll2Client;
  budget: CallBudget;
  normalizers: Normalizer[];
  counts: PollCounts;
  /** Changes found worth a push, in the order found. */
  changes: PushChange[];
  /** The same for Events (#116), found by the Events step. */
  eventChanges: EventPushChange[];
}

/** Hand each launch object in a response to every normalizer. Returns the LL2 ids seen. */
async function ingest(
  run: Run,
  items: unknown[],
  origin: PollOrigin,
  requestUrl: string,
  receivedAt: number,
  { absent = false } = {},
) {
  const ctx: NormalizeContext = {
    db: run.deps.db,
    settings: run.deps.settings,
    now: receivedAt,
    origin,
    absent,
    retrievedAt: iso(receivedAt),
    requestUrl,
    counts: run.counts,
    changes: run.changes,
  };
  const valid: Ll2Launch[] = [];
  for (const item of items) {
    run.counts.received++;
    const launch = validateLaunch(item);
    if (launch) valid.push(launch);
    else run.counts.malformed++;
  }
  for (const n of run.normalizers) await n.normalizePage(valid, ctx);
  return new Set(valid.map((l) => l.id));
}

/** Fetch every page from `firstUrl`, ingesting each. Returns LL2 ids seen and the number of pages. */
async function fetchPages(run: Run, firstUrl: string, origin: "incremental" | "sweep") {
  const seen = new Set<string>();
  let url: string | null = firstUrl;
  let pages = 0;
  while (url) {
    const { status, body, receivedAt } = await run.client.get(url, origin);
    if (status !== 200) throw new Ll2RequestError(status);
    const page = body as { results?: unknown; next?: unknown; count?: unknown };
    if (typeof page !== "object" || page === null || !Array.isArray(page.results)) {
      throw new Ll2UnavailableError(status, null, "LL2 page has no results list");
    }
    pages++;
    if (pages === 1 && origin === "sweep" && typeof page.count === "number") {
      // Size the next sweep's budget check from LL2's own count, saved now so that a sweep that
      // fails or runs out of budget part-way still teaches the planner how big the window is.
      const estimate = Math.max(1, Math.ceil(page.count / Math.max(page.results.length, 1)));
      await setPollState(run.deps.db, { sweepPages: estimate });
      if (!run.budget.canSpend("sweep", run.deps.now(), estimate - 1)) {
        throw new BudgetExhaustedError(`A sweep needs ${estimate} pages; not enough budget for the rest`);
      }
    }
    for (const id of await ingest(run, page.results, origin, url, receivedAt)) seen.add(id);
    const next = typeof page.next === "string" ? page.next : null;
    if (next && !run.client.isTrustedUrl(next)) {
      throw new Ll2RequestError(0, `LL2 pagination link is off the configured host or version: ${next}`);
    }
    url = next;
  }
  return { seen, pages };
}

async function runIncremental(run: Run, state: PollState): Promise<void> {
  const { db, settings, now } = run.deps;
  const start = now();
  await setPollState(db, { lastIncrementalAttemptAt: iso(start) });
  const cursor = iso(ms(state.cursorBase)! - settings.cursorOverlapMinutes * MINUTE);
  const windowEnd = iso(start + settings.windowDays * 86_400_000);
  await fetchPages(run, run.client.incrementalUrl(cursor, windowEnd), "incremental");
  // Recorded only now that every write of this poll has completed.
  await setPollState(db, {
    cursorBase: iso(start),
    lastIncrementalAt: iso(start),
    consecutiveFailures: 0,
    backoffUntil: null,
  });
}

async function runLookups(run: Run, limit: number): Promise<number> {
  const { db } = run.deps;
  let done = 0;
  for (const { launchId, sourceId } of await pendingLookups(db, limit)) {
    const url = run.client.lookupUrl(sourceId);
    const current = await getLaunchPollState(db, launchId);
    const ended = { inWindow: current?.inWindow ?? false, upcoming: false, lookupPending: false };
    let response: Awaited<ReturnType<Ll2Client["get"]>> | null = null;
    try {
      response = await run.client.get(url, "lookup");
    } catch (e) {
      // 429/5xx and budget stop the tick. Any other refusal concerns this id only: give up on it
      // (a later sweep that misses it again flags it again) and carry on with the rest.
      if (!(e instanceof Ll2RequestError)) throw e;
      run.deps.log?.("ll2-lookup-refused", { sourceId, status: e.status });
      await setLaunchPollState(db, launchId, { ...(current ?? ended), lookupPending: false });
      done++;
      continue;
    }
    if (response.status === 404) {
      // Gone from LL2: no longer upcoming; it keeps the last status we saw.
      await setLaunchPollState(db, launchId, ended);
    } else {
      await ingest(run, [response.body], "lookup", url, response.receivedAt, { absent: true });
      if ((await getLaunchPollState(db, launchId))?.lookupPending) {
        // Malformed or frozen, so the normalizer could not settle it. It is absent from the feed,
        // so it drops out of upcoming lists with the last status we saw, and cannot keep polling hot.
        await setLaunchPollState(db, launchId, ended);
      }
    }
    done++;
  }
  return done;
}

/** One detailed lookup by id per Launch, to fetch its Streams (#7, ADR-0006). */
async function runStreamLookups(run: Run, priority: "urgent" | "spare", limit: number): Promise<number> {
  let done = 0;
  // Read now, not when the tick was planned: this tick's sweep may have flagged Launches as missing.
  const { db, now, settings } = run.deps;
  const due = dueLookups(await streamLookupCandidates(db), now(), settings)[priority].slice(0, limit);
  for (const { launchId, sourceId, state, milestones } of due) {
    const url = run.client.lookupUrl(sourceId, "detailed");
    try {
      const response = await run.client.get(url, "lookup");
      // A 404 says nothing about Streams. Whether the Launch is gone is for the sweep to decide.
      if (response.status !== 404) await ingest(run, [response.body], "lookup", url, response.receivedAt);
    } catch (e) {
      // 429/5xx and budget stop the tick and leave the lookup owed. Any other refusal concerns this
      // id only: give up on it rather than repeat it every minute.
      if (!(e instanceof Ll2RequestError)) throw e;
      run.deps.log?.("ll2-lookup-refused", { sourceId, status: e.status });
    }
    await markLookupDone(db, launchId, state.targetTime, milestones);
    done++;
  }
  return done;
}

async function runSweep(run: Run, state: PollState): Promise<number> {
  const { db, settings, now } = run.deps;
  const start = now();
  const windowEnd = iso(start + settings.windowDays * 86_400_000);
  const { seen, pages } = await fetchPages(run, run.client.sweepUrl(windowEnd), "sweep");
  const absent = await flagAbsent(db, seen);
  const base = ms(state.cursorBase);
  await setPollState(db, {
    lastSweepAt: iso(start),
    sweepPages: pages,
    cursorBase: base !== null && base > start ? state.cursorBase : iso(start),
    consecutiveFailures: 0,
    backoffUntil: null,
  });
  return absent;
}

const noD1: D1Usage = { queries: 0, rowsRead: 0, rowsWritten: 0 };

/** The report of a tick that did nothing, and why. */
function idleReport(skipped: string): TickReport {
  return {
    skipped,
    plan: { incremental: false, urgent: 0, lookups: 0, sweep: false, spare: 0 },
    hot: false,
    incremental: "skipped",
    sweep: "skipped",
    lookupsDone: 0,
    streamLookupsDone: 0,
    absentFlagged: 0,
    counts: emptyCounts(),
    push: noPush(),
    d1: noD1,
    nextDueStored: false,
  };
}

export async function runTick(input: PollerDeps): Promise<TickReport> {
  // Every query of the tick is counted, so the log says what each tick cost D1.
  const meter = new D1Meter();
  const deps = { ...input, db: meterD1(input.db, meter) };
  const { db } = deps;
  const log = deps.log ?? ((event, data) => console.log(JSON.stringify({ event, ...data })));
  const now = deps.now();
  const finish = (report: TickReport) => {
    report.d1 = meter.snapshot();
    // What the tick sent to phones, counted once it is known. An idle tick has nothing to count.
    const metrics = deps.metrics ?? noMetrics;
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "sent", count: report.push.sent });
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "failed", count: report.push.failed });
    // The same messages by what they were about, so the dataset can say whether a "stream live" went out.
    for (const [kind, n] of Object.entries(report.push.kinds)) {
      metrics.record({ activity: ACTIVITY.pushSend, used: `change:${kind}`, outcome: "sent", count: n.sent });
      metrics.record({ activity: ACTIVITY.pushSend, used: `change:${kind}`, outcome: "failed", count: n.failed });
    }
    log("ll2-poll", { ...report });
    return report;
  };

  // A tick before the time the last busy tick expected the next work to be due stops here, after one
  // row: it needs no lease, and reads and writes nothing else.
  const due = await getNextDueAt(db);
  if (due !== null && now < due) return finish(idleReport(`nothing due until ${iso(due)}`));

  if (!(await acquireTickLease(db, now, TICK_LEASE))) return finish(idleReport("another tick is running"));
  let report: TickReport;
  try {
    report = await tick({ ...deps, log }, now, meter);
  } finally {
    await releaseTickLease(db);
  }
  return finish(report);
}

async function tick(deps: PollerDeps & { log: NonNullable<PollerDeps["log"]> }, now: number, meter: D1Meter): Promise<TickReport> {
  const { db, settings, log } = deps;

  const state = await getPollState(db);
  const calls = await loadCalls(db, now);
  const hot = isHot(await upcomingLaunches(db), now, settings);
  const due = dueLookups(await streamLookupCandidates(db), now, settings);
  const plan = planTick({
    now,
    settings,
    hot,
    lastIncrementalAttemptAt: ms(state.lastIncrementalAttemptAt),
    lastSweepAt: ms(state.lastSweepAt),
    hasCursor: state.cursorBase !== null,
    backoffUntil: ms(state.backoffUntil),
    pendingLookups: await countPendingLookups(db),
    sweepPagesEstimate: state.sweepPages,
    urgentLookups: due.urgent.length,
    spareLookups: due.spare.length,
    calls,
  });

  const budget = budgetFor({ settings, hot, calls });
  const run: Run = {
    deps,
    client: new Ll2Client({ db, settings, fetch: deps.fetch, now: deps.now, budget, metrics: deps.metrics }),
    budget,
    normalizers: deps.normalizers ?? DEFAULT_NORMALIZERS,
    counts: emptyCounts(),
    changes: [],
    eventChanges: [],
  };
  const report: TickReport = {
    plan,
    hot,
    incremental: plan.incremental ? "not-run" : "skipped",
    sweep: plan.sweep ? "not-run" : "skipped",
    lookupsDone: 0,
    streamLookupsDone: 0,
    absentFlagged: 0,
    counts: run.counts,
    push: noPush(),
    d1: noD1,
    nextDueStored: false,
  };

  try {
    if (plan.incremental) {
      report.incremental = "failed";
      await runIncremental(run, state);
      report.incremental = "ok";
    }
    if (plan.urgent > 0) report.streamLookupsDone += await runStreamLookups(run, "urgent", plan.urgent);
    if (plan.lookups > 0) report.lookupsDone = await runLookups(run, plan.lookups);
    if (plan.sweep) {
      report.sweep = "failed";
      report.absentFlagged = await runSweep(run, state);
      report.sweep = "ok";
    }
    if (plan.spare > 0) report.streamLookupsDone += await runStreamLookups(run, "spare", plan.spare);
    // Events share the budget and the backoff: a fetch is due on its own cadence, whatever the Launch plan was.
    report.events = await pollEvents({ db, settings, client: run.client, budget, now: deps.now, state: await getPollState(db) });
    for (const part of [report.events.upcoming, report.events.previous]) if (part) run.eventChanges.push(...part.changes);
  } catch (e) {
    report.error = (e as Error).message;
    if (e instanceof BudgetExhaustedError) {
      if (report.incremental === "failed") report.incremental = "budget";
      if (report.sweep === "failed") report.sweep = "budget";
    } else if (e instanceof Ll2UnavailableError || e instanceof Ll2RequestError) {
      // Back off: stored data stays as it is and the freshness timestamps stop advancing. A request
      // LL2 refuses (for example a 400) backs off too, rather than being repeated every minute.
      const failures = (await getPollState(db)).consecutiveFailures + 1;
      const retryAfter = e instanceof Ll2UnavailableError ? e.retryAfterMs : null;
      const wait = retryAfter ?? Math.min(MAX_BACKOFF, MINUTE * 2 ** (failures - 1));
      await setPollState(db, { consecutiveFailures: failures, backoffUntil: iso(deps.now() + wait) });
    } else {
      // Writes already made stay, and the next poll will find them unchanged, so the phones are told now or never.
      report.push = await publishChanges(run, log, report);
      log("ll2-poll-error", { report: { ...report } });
      throw e;
    }
  }
  report.push = await publishChanges(run, log, report);
  // Only a saving: without it the next tick plans in full, as every tick once did. So it is left out
  // when the tick has used so many queries that it would take it past the Free plan's 50 per
  // invocation (the lease still has to be released), and its failure never fails a tick whose work is
  // done.
  if (meter.snapshot().queries + NEXT_DUE_QUERIES + 1 <= FREE_PLAN_QUERIES) {
    try {
      await storeNextDue(deps);
      report.nextDueStored = true;
    } catch (e) {
      log("ll2-next-due-failed", { error: e instanceof Error ? e.name : "unknown" });
    }
  }
  return report;
}

/**
 * Tell the phones about what the tick changed, now that its writes are done. Never throws: a message
 * that cannot be sent is counted, and the stored data is what it is.
 */
async function publishChanges(run: Run, log: NonNullable<PollerDeps["log"]>, report: TickReport): Promise<PushReport> {
  const launches = await publishLaunchChanges(run, log);
  const events = await publishEventChanges(run, log);
  if (events) report.eventPush = events;
  return launches;
}

/** Tells phones about the Events that changed (#116), the same best effort as the Launch messages. */
async function publishEventChanges(run: Run, log: NonNullable<PollerDeps["log"]>): Promise<TickReport["eventPush"]> {
  const changes = mergeEventChanges(run.eventChanges);
  const publish = run.deps.publish?.events;
  if (changes.length === 0 || !publish) return undefined;
  try {
    const { sent, failed } = await publish(changes);
    return { detected: changes.length, sent, failed };
  } catch (e) {
    log("push-failed", { error: e instanceof Error ? e.name : "unknown", changes: changes.length, kind: "event" });
    return { detected: changes.length, sent: 0, failed: changes.length };
  }
}

async function publishLaunchChanges(run: Run, log: NonNullable<PollerDeps["log"]>): Promise<PushReport> {
  const changes = mergeChanges(run.changes);
  if (changes.length === 0 || !run.deps.publish) return { ...noPush(), detected: changes.length };
  const kinds: PushReport["kinds"] = {};
  const count = (sent: boolean[]) => {
    changes.forEach((change, i) => {
      for (const kind of change.kinds) {
        const n = (kinds[kind] ??= { sent: 0, failed: 0 });
        if (sent[i]) n.sent++;
        else n.failed++;
      }
    });
  };
  try {
    const { sent, failed, results } = await run.deps.publish(changes);
    // A publisher that does not say which were sent sent the first ones, as the FCM one does.
    count(results ?? changes.map((_, i) => i < sent));
    return { detected: changes.length, sent, failed, kinds };
  } catch (e) {
    log("push-failed", { error: e instanceof Error ? e.name : "unknown", changes: changes.length });
    count(changes.map(() => false));
    return { detected: changes.length, sent: 0, failed: changes.length, kinds };
  }
}

/** Work out, from the state this tick leaves, when the next tick that can do anything is due. */
async function storeNextDue(deps: PollerDeps): Promise<void> {
  const { db, settings } = deps;
  const now = deps.now();
  const state = await getPollState(db);
  const wake = nextDueAt({
    now,
    settings,
    lastIncrementalAttemptAt: ms(state.lastIncrementalAttemptAt),
    lastSweepAt: ms(state.lastSweepAt),
    hasCursor: state.cursorBase !== null,
    backoffUntil: ms(state.backoffUntil),
    pendingLookups: await countPendingLookups(db),
    sweepPagesEstimate: state.sweepPages,
    calls: await loadCalls(db, now, { prune: false }),
    launches: await upcomingLaunches(db),
    candidates: await streamLookupCandidates(db),
  });
  // A flown or scrubbed Launch that has aged out of the list since the last look makes the stored copies out of
  // date, once. The next one to age out is a time to wake at, so an otherwise idle poller does not sleep past it.
  const ageing = await recentAgeing(db, now, ms(state.recentCheckedAt), settings.recentHorizonHours);
  if (ageing.crossed > 0) await bumpReadVersion(db);
  const nextLeaves = ageing.nextLeavesAt !== null && ageing.nextLeavesAt > now ? Math.max(ageing.nextLeavesAt, now + 60_000) : null;
  // Events (#28): their next fetch, the moment one becomes hot, and the moment one leaves the list.
  const events = await eventsWake(db, now, settings, state);
  const wakes = [wake, nextLeaves, events].filter((t): t is number => t !== null);
  await setPollState(db, { nextDueAt: iso(Math.min(...wakes)), recentCheckedAt: iso(now) });
}
