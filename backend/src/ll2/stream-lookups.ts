// When a Launch's Streams are fetched by a detailed lookup (#7, ADR-0006). Pure functions of an
// injected clock and stored state, so behaviour is tested deterministically.

import { classifyPrecision } from "./precision";
import type { Settings } from "./settings";

const MINUTE = 60_000;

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
}

export const NEW_LOOKUP_STATE: StreamLookupState = { targetTime: null, targetSince: null, firstDone: false, done: [] };

/** The state after a poll at `seenAt` shows a Launch with this target time. */
export function observeTarget(
  state: StreamLookupState,
  launch: { targetTime: string | null; targetTimePrecision: string | null },
  seenAt: string,
): StreamLookupState {
  const hourKnown = classifyPrecision(launch.targetTimePrecision) === "hour-or-better";
  const targetTime = hourKnown ? launch.targetTime : null;
  if (targetTime === state.targetTime) return state;
  return { ...state, targetTime, targetSince: targetTime === null ? null : seenAt, done: [] };
}

export interface LookupCandidate {
  launchId: number;
  sourceId: string;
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
 * The lookups due now, one per Launch. `urgent` ones have a deadline. `spare` ones wait for budget
 * nothing else wants: the one made when a target time is first known to the hour.
 */
export function dueLookups(candidates: LookupCandidate[], now: number, settings: Settings): { urgent: DueLookup[]; spare: DueLookup[] } {
  const urgent: DueLookup[] = [];
  const spare: DueLookup[] = [];
  for (const c of candidates) {
    const milestones = milestonesDue(c.state, now, settings);
    if (milestones.length) urgent.push({ ...c, milestones });
    else if (!c.state.firstDone && c.state.targetTime !== null) spare.push({ ...c, milestones });
  }
  return { urgent, spare };
}
