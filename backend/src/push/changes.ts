// What counts as a change worth telling phones about (issue #17, docs/push.md). Pure: the Launch and
// Pad normalizer already holds a Launch's stored and incoming values, so detecting a change costs no
// D1 query (ADR-0007).

import { classifyPrecision } from "../ll2/precision";

/** The fields of a Launch a change is judged on. */
export interface PushView {
  targetTime: string | null;
  /** As stated by the source; never collapsed (ADR-0005). */
  targetTimePrecision: string | null;
  status: string | null;
  /** 1 while the source says the webcast is on, 0 while it says not; null if never stated. */
  webcastLive: number | null;
}

/**
 * `target-time`: the time or its precision changed. `status`: the status, as given, changed. `scrub`: the
 * try was inferred Scrubbed (#6). `stream-live`: the Stream went live (LL2's `webcast_live` turned on).
 * `stream-ended`: LL2 turned `webcast_live` off after it was on. Both are LL2's claim about the Launch's
 * webcast; which Stream it is, is for the phone to read from the Launch (#19).
 */
export const CHANGE_KINDS = ["target-time", "status", "scrub", "stream-live", "stream-ended"] as const;
export type ChangeKind = (typeof CHANGE_KINDS)[number];

/** The changes from [before] to [after], in a fixed order. Nothing for an unchanged Launch. */
export function detectChanges(before: PushView, after: PushView): ChangeKind[] {
  const kinds: ChangeKind[] = [];
  if (before.targetTime !== after.targetTime || before.targetTimePrecision !== after.targetTimePrecision) kinds.push("target-time");
  if (before.status !== after.status) kinds.push("status");
  if (before.webcastLive !== 1 && after.webcastLive === 1) kinds.push("stream-live");
  // Only an explicit off after an on: a flag never stated (null) was never a Stream going live.
  if (before.webcastLive === 1 && after.webcastLive === 0) kinds.push("stream-ended");
  return kinds;
}

const knownToTheHour = (v: PushView) => v.targetTime !== null && classifyPrecision(v.targetTimePrecision) === "hour-or-better";

/**
 * Whether a change is worth a message. Date TBD and Time TBD Launches get no alerts on the phone
 * (CONTEXT.md), and their placeholder dates shift often, so a change between two such states is not
 * sent. One that gains or loses a time known to the hour is: the phone starts or stops its reminders.
 */
export function isPushWorthy(before: PushView, after: PushView): boolean {
  return knownToTheHour(before) || knownToTheHour(after);
}
