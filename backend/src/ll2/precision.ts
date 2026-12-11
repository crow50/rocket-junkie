// Target-time precision as Launch Library 2 states it (net_precision.name). Stored as given and
// never collapsed (ADR-0005); this module only answers questions about it when deciding.
//
// The names below follow LL2's documented precision list. If a real capture shows other spellings,
// add them here: an unrecognised value counts as coarse (not kept) and is counted by the poller.

export type PrecisionClass = "hour-or-better" | "month-or-finer" | "coarse" | "unrecognised";

const HOUR_OR_BETTER = new Set(["second", "minute", "hour"]);
const MONTH_OR_FINER = new Set(["morning", "afternoon", "day", "week", "fortnight", "month"]);
/** Coarser than an hour, but the day is known. */
const DAY_KNOWN = new Set(["morning", "afternoon", "day"]);
const COARSE = /^(quarter|half|year|fiscal year|q[1-4]|h[12])\b/i;

export function classifyPrecision(name: string | null | undefined): PrecisionClass {
  const key = (name ?? "").trim().toLowerCase();
  if (HOUR_OR_BETTER.has(key)) return "hour-or-better";
  if (MONTH_OR_FINER.has(key)) return "month-or-finer";
  if (key && COARSE.test(key)) return "coarse";
  return "unrecognised";
}

/** Precision Month or finer: the only Launches we keep. Hour-or-better is finer still. */
export function isMonthOrFiner(name: string | null | undefined): boolean {
  const c = classifyPrecision(name);
  return c === "hour-or-better" || c === "month-or-finer";
}

/**
 * Date TBD and Time TBD (CONTEXT.md) for a Target time. Hour or better counts as dated. A known day
 * without the hour is Time TBD. Anything coarser, missing or not recognised is Date TBD: an unseen
 * precision must never produce a countdown.
 */
export function targetTimeTbd(
  targetTime: string | null | undefined,
  precision: string | null | undefined,
): { dateTbd: boolean; timeTbd: boolean } {
  if (targetTime && classifyPrecision(precision) === "hour-or-better") return { dateTbd: false, timeTbd: false };
  if (targetTime && DAY_KNOWN.has((precision ?? "").trim().toLowerCase())) return { dateTbd: false, timeTbd: true };
  return { dateTbd: true, timeTbd: false };
}
