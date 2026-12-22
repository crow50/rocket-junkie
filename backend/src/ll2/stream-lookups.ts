// When a Launch's Streams are fetched by a detailed lookup (#7, ADR-0006). Pure functions of an
// injected clock and stored state, so behaviour is tested deterministically.

import { classifyPrecision } from "./precision";
import { FINAL_STATUS_IDS } from "./schedule";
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
