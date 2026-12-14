// Normalizers turn LL2 launch objects into records, one concern each. A poll response is fetched
// once and each page is handed to every normalizer, so later concerns (Streams #7, References #10,
// images #30) plug in here without another LL2 call. No raw payloads are stored (ADR-0004).

import {
  assertedStreams,
  attach,
  DomainError,
  getItem,
  launchPatchChanges,
  listFacts,
  liveLaunchesForSources,
  padPatchChanges,
  padsForSources,
  recordAssertion,
  recordInferredFact,
  scrubbedAmong,
  setPreviousLaunch,
  setStreamsWithdrawn,
  updateLaunch,
  updatePad,
  updateStream,
  type AssertedInput,
  type ClearableLaunchField,
  type DerivedInput,
  type Launch,
  type LaunchPatch,
} from "../domain";
import { classifyPrecision, isMonthOrFiner } from "./precision";
import { FINAL_STATUS_IDS } from "./schedule";
import { inferScrub, SCRUB_RULE } from "./scrub";
import type { DetailLevel, Settings } from "./settings";
import { streamList, type Ll2Launch, type Ll2Stream } from "./shape";
import {
  launchPollStates,
  saveStreamObservation,
  setLaunchPollState,
  streamLookupStates,
  type LaunchPollState,
} from "./state";
import { observeLaunch } from "./stream-lookups";

export const SOURCE_NAME = "Launch Library 2";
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
});

export interface NormalizeContext {
  db: D1Database;
  settings: Settings;
  now: number;
  origin: PollOrigin;
  /** The detail level the response was asked for. */
  detail: DetailLevel;
  /** A lookup of a Launch missing from the last sweep, which settles what became of it. */
  absent: boolean;
  /** When the response was received. */
  retrievedAt: string;
  /** The request URL, used when a record has no URL of its own. */
  requestUrl: string;
  counts: PollCounts;
}

export interface Normalizer {
  name: string;
  /** Handle one page of valid launch objects from a single response. */
  normalizePage(launches: Ll2Launch[], ctx: NormalizeContext): Promise<void>;
}

function asserted(ctx: NormalizeContext, sourceUrl: string | null): AssertedInput {
  return {
    class: "Asserted",
    source: SOURCE_NAME,
    method: `ll2-${ctx.origin}`,
    retrievedAt: ctx.retrievedAt,
    sourceUrl: sourceUrl ?? ctx.requestUrl,
  };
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

async function entityOf(db: D1Database, launchId: number): Promise<number> {
  return (await getItem(db, "launch", launchId, { includeUnverified: true }))!.entityId;
}

/**
 * Mark a held try Scrubbed (#6): a Derived fact naming the rule, derived from the stored Launch and
 * carrying the new LL2 assertion as its source. The Launch is frozen from now on (ADR-0004).
 */
async function markScrubbed(ctx: NormalizeContext, launch: Launch, l: Ll2Launch, evidence: string): Promise<void> {
  await recordInferredFact(
    ctx.db,
    { type: "launch", id: launch.id },
    { key: "status", value: "Scrubbed", evidence },
    derived(ctx, l.url, [await entityOf(ctx.db, launch.id)]),
  );
  ctx.counts.scrubbed++;
}

/** Link the next try to the scrubbed one, derived from the scrub and the next try's assertion. */
async function linkToScrubbed(ctx: NormalizeContext, launchId: number, scrubbedId: number, l: Ll2Launch): Promise<void> {
  const facts = await listFacts(ctx.db, { type: "launch", id: scrubbedId });
  const scrub = facts.find((f) => f.item.key === "status" && f.item.value === "Scrubbed")!;
  await setPreviousLaunch(ctx.db, launchId, scrubbedId, derived(ctx, l.url, [scrub.entityId, await entityOf(ctx.db, launchId)]));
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
        const padFields = { name: l.pad.name, latitude: l.pad.latitude, longitude: l.pad.longitude };
        const pad = pads.get(l.pad.id);
        if (pad) {
          if (padPatchChanges(pad, padFields)) await updatePad(db, pad.id, padFields, asserted(ctx, l.pad.url));
          padId = pad.id;
        } else {
          ({ id: padId } = await recordAssertion(db, { type: "pad", sourceId: l.pad.id, ...padFields }, asserted(ctx, l.pad.url)));
        }
        pads.set(l.pad.id, { id: padId, sourceId: l.pad.id, ...padFields });
      }

      const fields = launchFields(l, padId);
      const clear = explicitlyEmptied(l);
      // A held try that is Scrubbed is frozen (ADR-0004); LL2's record now describes the next try.
      let scrubbedTry = current && scrubbed.has(current.id) ? current : null;
      if (current && !scrubbedTry && launchPatchChanges(current, fields, clear)) {
        const verdict = inferScrub(current, { net: l.net, netPrecision: l.netPrecision, statusId: l.status.id }, ctx.now, ctx.settings);
        if (verdict.kind === "scrub") {
          await markScrubbed(ctx, current, l, verdict.evidence);
          scrubbed.add(current.id);
          scrubbedTry = current;
        } else {
          try {
            await updateLaunch(db, current.id, fields, asserted(ctx, l.url), { clear });
            ctx.counts.updated++;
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
      } else {
        ({ id: launchId } = await recordAssertion(db, { type: "launch", ...fields, name: l.name }, asserted(ctx, l.url)));
        ctx.counts.created++;
        if (scrubbedTry) await linkToScrubbed(ctx, launchId, scrubbedTry.id, l);
      }
      const before = states.get(launchId);
      // The feed lists upcoming Launches. A lookup of one missing from it decides for itself; any
      // other lookup (for Streams, #7) says nothing either way, so an Overdue Launch stays listed.
      const upcoming = ctx.origin !== "lookup" ? true : ctx.absent ? !hasEnded(l, ctx.now) : (before?.upcoming ?? true);
      const state = { inWindow, upcoming, lookupPending: false };
      if (!sameState(before, state)) await setLaunchPollState(db, launchId, state);
    }
  },
};

/**
 * Store a Launch's whole stream list (ADR-0006): one Stream per distinct URL, holding what LL2 now
 * says. One it asserted before and no longer lists is withdrawn.
 */
async function storeStreams(ctx: NormalizeContext, launchId: number, list: Ll2Stream[], sourceUrl: string | null) {
  const { db } = ctx;
  const prov: AssertedInput = { ...asserted(ctx, sourceUrl), method: "vid_urls" };
  const held = await assertedStreams(db, launchId, SOURCE_NAME);
  // A URL listed twice is one Stream; the first entry stands.
  const byUrl = new Map<string, Ll2Stream>();
  for (const s of list) if (!byUrl.has(s.url)) byUrl.set(s.url, s);
  for (const { url, live, ...rest } of byUrl.values()) {
    const fields = { ...rest, live: live === null ? null : Number(live) };
    const stream = held.get(url);
    if (stream) {
      await updateStream(db, stream, fields, prov);
      if (stream.withdrawnAt !== null) await setStreamsWithdrawn(db, [stream.id], null);
    } else {
      const { id } = await recordAssertion(db, { type: "stream", url, ...fields }, prov);
      await attach(db, { type: "launch", id: launchId }, { type: "stream", id }, prov);
    }
  }
  const gone = [...held.values()].filter((s) => !byUrl.has(s.url) && s.withdrawnAt === null);
  await setStreamsWithdrawn(db, gone.map((s) => s.id), ctx.retrievedAt);
}

/** The Stream normalizer (issue #7). Runs after `launchAndPad`, on the Launches that one holds. */
export const launchStreams: Normalizer = {
  name: "streams",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await liveLaunchesForSources(db, launches.map((l) => l.id));
    // LL2's record of a Scrubbed try now describes the next one: nothing in it is about this try.
    const scrubbed = await scrubbedAmong(db, [...held.values()].map((l) => l.id));
    for (const [sourceId, launch] of held) if (scrubbed.has(launch.id)) held.delete(sourceId);
    const states = await streamLookupStates(db, [...held.values()].map((l) => l.id));
    for (const launch of held.values()) {
      const before = states.get(launch.id);
      const after = observeLaunch(before, launch, ctx.retrievedAt);
      if (after !== before) await saveStreamObservation(db, launch.id, after);
    }
    // Only a `detailed` response carries the whole stream list.
    if (ctx.detail !== "detailed") return;
    for (const l of launches) {
      const launch = held.get(l.id);
      const list = streamList(l.raw);
      if (launch && list) await storeStreams(ctx, launch.id, list, l.url);
    }
  },
};

export const DEFAULT_NORMALIZERS: Normalizer[] = [launchAndPad, launchStreams];
