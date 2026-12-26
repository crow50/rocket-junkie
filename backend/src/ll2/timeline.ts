// The timeline normalizer (#107): a Launch's planned steps from a `detailed` response, kept with Asserted Provenance. Each step has a
// `relative_time` (an ISO 8601 duration from liftoff, negative before it) and a `type` whose `abbrev` names the step. Only a detailed
// response carries a timeline, so only one is read. A response with no `timeline` field changes nothing; a present and empty one
// replaces what was stored (LL2 saying it lists none). A scrubbed try is left as it is: LL2's record now describes the next try.

import { liveLaunchesForSources, scrubbedAmong, setTimeline, timelinesFor, type AssertedInput } from "../domain";
import type { Normalizer } from "./normalizers";
import { isoDurationSeconds } from "./rocket";
import { isObj, ll2Assertion, str } from "./shape";

export interface TimelineStep {
  /** Seconds from liftoff: negative before it. */
  offsetSeconds: number;
  /** The step's name, as LL2 abbreviates it ("Max-Q", "Stage 1 Landing"), including names not seen before. */
  name: string;
  description: string | null;
}

/** Whole seconds of an ISO 8601 duration that may be negative (`-PT38M`); null when it cannot be read. */
export function signedDurationSeconds(v: unknown): number | null {
  if (typeof v !== "string") return null;
  const negative = v.startsWith("-");
  const seconds = isoDurationSeconds(negative ? v.slice(1) : v);
  if (seconds === null) return null;
  return negative && seconds !== 0 ? -seconds : seconds;
}

/**
 * What a launch object says of its planned timeline: the readable steps in LL2's order (a step repeated is kept as given), and how many
 * could not be read. Null when the object has no `timeline` list at all.
 */
export function timelineOf(raw: Record<string, unknown>): { steps: TimelineStep[]; dropped: number } | null {
  if (!Array.isArray(raw.timeline)) return null;
  const steps: TimelineStep[] = [];
  let dropped = 0;
  for (const item of raw.timeline) {
    const type = isObj(item) && isObj(item.type) ? item.type : null;
    const offsetSeconds = isObj(item) ? signedDurationSeconds(item.relative_time) : null;
    const name = type ? str(type.abbrev) : null;
    if (offsetSeconds === null || name === null) {
      dropped++;
      continue;
    }
    steps.push({ offsetSeconds, name, description: type ? str(type.description) : null });
  }
  return { steps, dropped };
}

export const timeline: Normalizer = {
  name: "timeline",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const detailed = launches.filter((l) => l.raw.response_mode === "detailed");
    if (detailed.length === 0) return;
    const held = await liveLaunchesForSources(db, detailed.map((l) => l.id));
    const scrubbed = await scrubbedAmong(db, [...held.values()].map((l) => l.id));
    const stored = await timelinesFor(db, [...held.values()].map((l) => l.id));

    for (const l of detailed) {
      const launch = held.get(l.id);
      if (!launch || scrubbed.has(launch.id) || launch.status === "Scrubbed") continue;
      const seen = timelineOf(l.raw);
      if (!seen) continue;
      const steps = JSON.stringify(seen.steps);
      if (steps === stored.get(launch.id)) continue;
      const prov: AssertedInput = { ...ll2Assertion(ctx, l.url), method: "timeline" };
      await setTimeline(db, launch.id, steps, seen.dropped, prov);
    }
  },
};
