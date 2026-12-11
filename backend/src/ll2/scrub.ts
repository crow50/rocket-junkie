// Scrub inference (#6, ADR-0003). LL2 keeps one mutable record per launch and has no structured
// scrub data, so a scrub is inferred when a held Launch's target time moves later after its try was
// under way. Pure: a function of the stored Launch, the observed LL2 launch and the observation time.
// Terms follow CONTEXT.md.

import { FINAL_STATUS_IDS } from "./schedule";

/** Recorded as the agent of every scrub this rule produces. Bump the version when the rule changes. */
export const SCRUB_RULE = { name: "scrub-inference", version: "1" } as const;

const MINUTE = 60_000;
/** LL2 status ids that report liftoff or an outcome: In Flight and every final outcome. */
const LIFTOFF_STATUS_IDS = new Set(["6", ...FINAL_STATUS_IDS]);

export interface ScrubSettings {
  /** L: a try is under way from this long before the stored target time. */
  scrubLeadMinutes: number;
  /** M: a move counts as a scrub only if it lands this far beyond the stored window end. */
  scrubMarginMinutes: number;
}

export interface StoredTarget {
  targetTime: string | null;
  targetTimePrecision: string | null;
  windowEnd: string | null;
  /** LL2's status id as last stored. */
  statusSourceId: string | null;
}

export interface ObservedTarget {
  net: string | null;
  netPrecision: string | null;
  /** LL2's status id. */
  statusId: string;
}

/** A delay (or no move at all) is applied as an ordinary change; a scrub forks a new try. */
export type ScrubVerdict = { kind: "delay" } | { kind: "scrub"; evidence: string };

export function inferScrub(
  stored: StoredTarget,
  observed: ObservedTarget,
  observedAt: number,
  settings: ScrubSettings,
): ScrubVerdict {
  const delay = { kind: "delay" } as const;
  if (!stored.targetTime || !observed.net) return delay;
  const storedTarget = Date.parse(stored.targetTime);
  const newTarget = Date.parse(observed.net);
  // A coarser precision counts as later regardless of its placeholder date.
  const coarser = precisionRank(observed.netPrecision) > precisionRank(stored.targetTimePrecision);
  if (!coarser && !(newTarget > storedTarget)) return delay;
  // 3. LL2 reports no liftoff or outcome, now or when we last stored it (then the try was made).
  // An unseen status is not liftoff evidence.
  if (LIFTOFF_STATUS_IDS.has(observed.statusId) || LIFTOFF_STATUS_IDS.has(stored.statusSourceId ?? "")) return delay;
  // 1. The try was under way.
  if (observedAt < storedTarget - settings.scrubLeadMinutes * MINUTE) return delay;
  // 2. The new target is well beyond the stored window.
  const windowEnd = Date.parse(stored.windowEnd ?? stored.targetTime);
  if (!coarser && !(newTarget > windowEnd + settings.scrubMarginMinutes * MINUTE)) return delay;
  return { kind: "scrub", evidence: evidence(stored, observed, observedAt) };
}

/** Finest first. Names as LL2 states them; anything unrecognised ranks coarsest, like precision.ts. */
const PRECISION_ORDER = [
  ["second"],
  ["minute"],
  ["hour"],
  ["morning", "afternoon"],
  ["day"],
  ["week"],
  ["fortnight"],
  ["month"],
  ["quarter", "q1", "q2", "q3", "q4"],
  ["half", "h1", "h2"],
  ["year", "fiscal year"],
];
function precisionRank(name: string | null): number {
  const key = (name ?? "").trim().toLowerCase();
  const rank = PRECISION_ORDER.findIndex((names) => names.some((n) => key === n || key.startsWith(`${n} `)));
  return rank === -1 ? PRECISION_ORDER.length : rank;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const pad2 = (n: number) => String(n).padStart(2, "0");

/** A target time as precise as its precision allows, naming the precision when coarser than an hour. */
function formatTarget(iso: string, precision: string | null): string {
  const d = new Date(iso);
  const rank = precisionRank(precision);
  const day = `${MONTHS[d.getUTCMonth()]} ${d.getUTCDate()} ${d.getUTCFullYear()}`;
  if (rank <= precisionRank("Hour")) return `${day}, ${pad2(d.getUTCHours())}:${pad2(d.getUTCMinutes())} UTC`;
  let shown = String(d.getUTCFullYear());
  if (rank <= precisionRank("Fortnight")) shown = day;
  else if (rank <= precisionRank("Month")) shown = `${MONTHS[d.getUTCMonth()]} ${d.getUTCFullYear()}`;
  return `${shown} (${precision ?? "unknown precision"})`;
}

function formatDuration(ms: number): string {
  const total = Math.round(Math.abs(ms) / MINUTE);
  const h = Math.floor(total / 60);
  const min = total % 60;
  return [h ? `${h} h` : "", min || !h ? `${min} min` : ""].filter(Boolean).join(" ");
}

function evidence(stored: StoredTarget, observed: ObservedTarget, observedAt: number): string {
  const lead = Date.parse(stored.targetTime!) - observedAt;
  const when = lead === 0 ? "at" : `${formatDuration(lead)} ${lead > 0 ? "before" : "after"}`;
  return `Scrub inferred: moved to ${formatTarget(observed.net!, observed.netPrecision)}, ${when} the target of ${formatTarget(stored.targetTime!, stored.targetTimePrecision)}`;
}
