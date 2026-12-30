// Normalizers turn LL2 launch objects into records, one concern each. A poll response is fetched
// once and each page is handed to every normalizer, so later concerns (Streams #7, References #10,
// images #30) plug in here without another LL2 call. No raw payloads are stored (ADR-0004).

import {
  activeLaunchesForSources,
  applyLaunchUpdate,
  createLaunchRetry,
  DomainError,
  launchPatchChanges,
  liveLaunchesForSources,
  padsForSources,
  recordAssertion,
  recordScrubFact,
  scrubbedAmong,
  upsertPad,
  type ClearableLaunchField,
  type DerivedInput,
  type Launch,
  type LaunchPatch,
} from "../domain";
import { FINAL_STATUS_IDS } from "../launch-queries";
import { detectChanges, isPushWorthy, type ChangeKind, type PushView } from "../push/changes";
import type { PushChange } from "../push/message";
import { classifyPrecision, isMonthOrFiner } from "./precision";
import { inferScrub, SCRUB_RULE } from "./scrub";
import type { Settings } from "./settings";
import { ll2Assertion, type Ll2Launch } from "./shape";
import { references } from "./references";
import { rocketDetail } from "./rocket-detail";
import { timeline } from "./timeline";
import { streams } from "./streams";
import { launchPollStates, setLaunchPollState, type LaunchPollState } from "./state";

export type PollOrigin = "incremental" | "sweep" | "lookup";

/** Counts of what a poll skipped or did, for the log. */
export interface PollCounts {
  received: number;
  malformed: number;
  coarsePrecision: number;
  unrecognisedPrecision: number;
  outsideWindow: number;
  created: number;
  updated: number;
  frozen: number;
  /** Held tries inferred Scrubbed (#6). */
  scrubbed: number;
  /** Links not made References (#10): an unlisted `info_urls` type, social media, or not https. */
  linksUnlistedType: number;
  linksSocial: number;
  linksNotHttps: number;
}
export const emptyCounts = (): PollCounts => ({
  received: 0,
  malformed: 0,
  coarsePrecision: 0,
  unrecognisedPrecision: 0,
  outsideWindow: 0,
  created: 0,
  updated: 0,
  frozen: 0,
  scrubbed: 0,
  linksUnlistedType: 0,
  linksSocial: 0,
  linksNotHttps: 0,
});

export interface NormalizeContext {
  db: D1Database;
  settings: Settings;
  now: number;
  origin: PollOrigin;
  /** A lookup of a Launch missing from the last sweep, which settles what became of it. */
  absent: boolean;
  /** When the response was received. */
  retrievedAt: string;
  /** The request URL, used when a record has no URL of its own. */
  requestUrl: string;
  counts: PollCounts;
  /** Changes found worth telling phones about (#17), collected as the page is stored and published after the tick's writes. */
  changes: PushChange[];
  /**
   * Active (live, non-scrubbed) Launches for this page, keyed by LL2 source id (#217).
   * Populated by `launchAndPad` so downstream normalizers (`streams`, `references`, `rocketDetail`,
   * `timeline`) skip redundant D1 queries; falls back to one `activeLaunchesForSources` query when
   * a normalizer runs standalone.
   */
  activeLaunches?: Map<string, Launch>;
}

/**
 * Active (live, non-scrubbed) Launches for the given LL2 launch objects, reusing the page cache
 * populated by `launchAndPad` whenever present (#217).
 */
export async function resolveActiveLaunches(launches: Ll2Launch[], ctx: NormalizeContext): Promise<Map<string, Launch>> {
  if (ctx.activeLaunches) return ctx.activeLaunches;
  const loaded = await activeLaunchesForSources(
    ctx.db,
    launches.map((l) => l.id),
  );
  ctx.activeLaunches = loaded;
  return loaded;
}

export interface Normalizer {
  name: string;
  /** Handle one page of valid launch objects from a single response. */
  normalizePage(launches: Ll2Launch[], ctx: NormalizeContext): Promise<void>;
}

/** Inside the window ahead with precision Month or finer: the only Launches we keep. */
export function isInWindow(l: Ll2Launch, now: number, settings: Settings): boolean {
  if (!l.net || !isMonthOrFiner(l.netPrecision)) return false;
  return Date.parse(l.net) <= now + settings.windowDays * 86_400_000;
}

/** Ended: a final outcome, or a target time that has passed (used only for missing Launches). */
function hasEnded(l: Ll2Launch, now: number): boolean {
  return FINAL_STATUS_IDS.has(l.status.id) || (l.net !== null && Date.parse(l.net) <= now);
}

function launchFields(l: Ll2Launch, padId: number | null): LaunchPatch {
  return {
    name: l.name,
    targetTime: l.net,
    targetTimePrecision: l.netPrecision,
    status: l.status.name,
    statusSourceId: l.status.id,
    statusAbbrev: l.status.abbrev,
    windowStart: l.windowStart,
    windowEnd: l.windowEnd,
    rocketName: l.rocketName,
    agencyName: l.agency?.name ?? null,
    agencySourceId: l.agency?.id ?? null,
    missionName: l.mission?.name ?? null,
    missionDescription: l.mission?.description ?? null,
    webcastLive: l.webcastLive === null ? null : Number(l.webcastLive),
    padId,
    sourceId: l.id,
  };
}

/**
 * Detail fields LL2 explicitly emptied (present and null), which are cleared. A field missing
 * from the response (a lighter detail level may omit it) never retracts a value (ADR-0004).
 */
function explicitlyEmptied(l: Ll2Launch): ClearableLaunchField[] {
  const raw = l.raw;
  const isNull = (v: unknown) => v === null;
  const out: ClearableLaunchField[] = [];
  if (isNull(raw.window_start)) out.push("windowStart");
  if (isNull(raw.window_end)) out.push("windowEnd");
  if (isNull(raw.mission)) out.push("missionName", "missionDescription");
  else if (l.mission && l.mission.description === null) out.push("missionDescription");
  if (isNull(raw.launch_service_provider)) out.push("agencyName", "agencySourceId");
  if (isNull(raw.rocket)) out.push("rocketName");
  if (l.status.abbrev === null) out.push("statusAbbrev");
  return out;
}

function derived(ctx: NormalizeContext, sourceUrl: string | null, derivedFrom: number[]): DerivedInput {
  return {
    class: "Derived",
    rule: SCRUB_RULE.name,
    ruleVersion: SCRUB_RULE.version,
    method: "target-time-moved",
    retrievedAt: ctx.retrievedAt,
    sourceUrl: sourceUrl ?? ctx.requestUrl,
    derivedFrom,
  };
}

/**
 * Record a change for the phones, unless it is between two states that get no alerts. `stream-live` is
 * not sent from here: the phone reads the Launch's Streams when it arrives, and the poll that sees the
 * webcast turn on has not stored them yet. The Streams normalizer sends it after the lookup that has
 * (#19, docs/push.md).
 */
function noteChange(ctx: NormalizeContext, current: Launch, l: Ll2Launch, after: PushView, detected: ChangeKind[]) {
  const kinds = detected.filter((k) => k !== "stream-live");
  if (kinds.length === 0 || !isPushWorthy(current, after)) return;
  ctx.changes.push({
    launch: {
      id: current.id,
      name: l.name || current.name,
      status: after.status,
      targetTime: after.targetTime,
      targetTimePrecision: after.targetTimePrecision,
      agencySourceId: l.agency?.id ?? current.agencySourceId,
    },
    padSourceId: l.pad?.id ?? null,
    kinds,
  });
}

const sameState = (a: LaunchPollState | undefined, b: LaunchPollState) =>
  a !== undefined && a.inWindow === b.inWindow && a.upcoming === b.upcoming && a.lookupPending === b.lookupPending;

/**
 * The Launch-and-Pad normalizer (issue #4). Held Launches, Pads and poll state for the page are
 * loaded in a few queries, and an unchanged record costs no write.
 */
export const launchAndPad: Normalizer = {
  name: "launch-and-pad",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await liveLaunchesForSources(db, launches.map((l) => l.id));
    const pads = await padsForSources(db, launches.flatMap((l) => (l.pad ? [l.pad.id] : [])));
    const states = await launchPollStates(db, [...held.values()].map((l) => l.id));
    const scrubbed = await scrubbedAmong(db, [...held.values()].map((l) => l.id));
    const active = new Map<string, Launch>();

    for (const l of launches) {
      const inWindow = isInWindow(l, ctx.now, ctx.settings);
      const current = held.get(l.id);
      if (!current && !inWindow) {
        const precision = classifyPrecision(l.netPrecision);
        if (precision === "coarse") ctx.counts.coarsePrecision++;
        else if (precision === "unrecognised") ctx.counts.unrecognisedPrecision++;
        else ctx.counts.outsideWindow++;
        continue;
      }

      let padId: number | null = null;
      if (l.pad) {
        const pad = await upsertPad(
          db,
          l.pad.id,
          { name: l.pad.name, latitude: l.pad.latitude, longitude: l.pad.longitude },
          ll2Assertion(ctx, l.pad.url),
          pads.get(l.pad.id),
        );
        pads.set(l.pad.id, pad);
        padId = pad.id;
      }

      const fields = launchFields(l, padId);
      const clear = explicitlyEmptied(l);
      // A held try that is Scrubbed is frozen (ADR-0004); LL2's record now describes the next try.
      let scrubbedTry = current && scrubbed.has(current.id) ? current : null;
      let scrubFactEntityId: number | undefined;
      let latestLaunch: Launch | undefined = current;

      if (current && !scrubbedTry && launchPatchChanges(current, fields, clear)) {
        const verdict = inferScrub(current, { net: l.net, netPrecision: l.netPrecision, statusId: l.status.id }, ctx.now, ctx.settings);
        if (verdict.kind === "scrub") {
          const fact = await recordScrubFact(db, current.id, verdict.evidence, (entityId) => derived(ctx, l.url, [entityId]));
          scrubFactEntityId = fact.entityId;
          ctx.counts.scrubbed++;
          // The try keeps its own target time and goes to Scrubbed (a Derived status, ADR-0004).
          noteChange(ctx, current, l, { ...current, status: "Scrubbed" }, ["scrub"]);
          scrubbed.add(current.id);
          scrubbedTry = current;
        } else {
          try {
            const { updated, launch } = await applyLaunchUpdate(db, current, fields, ll2Assertion(ctx, l.url), { clear });
            latestLaunch = launch;
            if (updated) {
              ctx.counts.updated++;
              noteChange(ctx, current, l, launch, detectChanges(current, launch));
            }
          } catch (e) {
            // Frozen by a status the source itself gave as Scrubbed.
            if (!(e instanceof DomainError)) throw e;
            ctx.counts.frozen++;
            continue;
          }
        }
      }

      let launchId: number;
      if (current && !(scrubbedTry && inWindow)) {
        // Unchanged, updated, or Scrubbed with no target we keep yet: the next try waits for one.
        if (scrubbedTry) ctx.counts.frozen++;
        launchId = current.id;
        if (latestLaunch && !scrubbedTry && latestLaunch.status !== "Scrubbed") {
          held.set(l.id, latestLaunch);
          active.set(l.id, latestLaunch);
        }
      } else {
        const createdItem = { type: "launch" as const, ...fields, name: l.name };
        const created = scrubbedTry
          ? await createLaunchRetry(
              db,
              createdItem,
              scrubbedTry.id,
              ll2Assertion(ctx, l.url),
              (factEntityId, newLaunchEntityId) => derived(ctx, l.url, [factEntityId, newLaunchEntityId]),
              scrubFactEntityId,
            )
          : await recordAssertion(db, createdItem, ll2Assertion(ctx, l.url));
        launchId = created.id;
        ctx.counts.created++;
        const newLaunch: Launch = {
          id: launchId,
          name: l.name,
          targetTime: fields.targetTime ?? null,
          targetTimePrecision: fields.targetTimePrecision ?? null,
          status: fields.status ?? null,
          padId: fields.padId ?? null,
          sourceId: fields.sourceId ?? null,
          statusSourceId: fields.statusSourceId ?? null,
          statusAbbrev: fields.statusAbbrev ?? null,
          windowStart: fields.windowStart ?? null,
          windowEnd: fields.windowEnd ?? null,
          rocketName: fields.rocketName ?? null,
          agencyName: fields.agencyName ?? null,
          agencySourceId: fields.agencySourceId ?? null,
          missionName: fields.missionName ?? null,
          missionDescription: fields.missionDescription ?? null,
          webcastLive: fields.webcastLive ?? null,
        };
        held.set(l.id, newLaunch);
        if (newLaunch.status !== "Scrubbed") active.set(l.id, newLaunch);
      }
      const before = states.get(launchId);
      // The feed lists upcoming Launches. A lookup of one missing from it decides for itself; any
      // other lookup (for Streams, #7) says nothing either way, so an Overdue Launch stays listed.
      const upcoming = ctx.origin !== "lookup" ? true : ctx.absent ? !hasEnded(l, ctx.now) : (before?.upcoming ?? true);
      const state = { inWindow, upcoming, lookupPending: false };
      if (!sameState(before, state)) {
        await setLaunchPollState(db, launchId, state);
        states.set(launchId, state);
      }
    }
    ctx.activeLaunches = active;
  },
};

export const DEFAULT_NORMALIZERS: Normalizer[] = [launchAndPad, streams, references, rocketDetail, timeline];
