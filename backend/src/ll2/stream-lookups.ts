// When a Launch's Streams are fetched by a detailed lookup (#7, ADR-0006). Pure functions of an
// injected clock and stored state, so behaviour is tested deterministically.

import { classifyPrecision } from "./precision";

/** What the poller remembers about a Launch's Stream lookups. */
export interface StreamLookupState {
  /** The hour-or-better target time lookups follow; null while the target is coarser. */
  targetTime: string | null;
  /** The lookup made when the target time was first known to the hour has happened. */
  firstDone: boolean;
}

export const NEW_LOOKUP_STATE: StreamLookupState = { targetTime: null, firstDone: false };

/** The state after a poll shows a Launch with this target time. */
export function observeTarget(
  state: StreamLookupState,
  launch: { targetTime: string | null; targetTimePrecision: string | null },
): StreamLookupState {
  const hourKnown = classifyPrecision(launch.targetTimePrecision) === "hour-or-better";
  return { ...state, targetTime: hourKnown ? launch.targetTime : null };
}

export interface LookupCandidate {
  launchId: number;
  sourceId: string;
  state: StreamLookupState;
}

/**
 * The lookups due now. `spare` lookups wait for budget nothing else wants: the one made when a
 * target time is first known to the hour.
 */
export function dueLookups(candidates: LookupCandidate[]): { spare: LookupCandidate[] } {
  return { spare: candidates.filter((c) => !c.state.firstDone && c.state.targetTime !== null) };
}
