// What a Launch's status means for a client, decided once here (issue #47). The app used to work this out
// itself, so a status LL2 adds later needed an app release; now it passes through as "unknown" with its name
// unchanged (ADR-0005).

import { targetTimeTbd } from "./ll2/precision";

export type LaunchState = "go" | "to-be-confirmed" | "hold" | "in-flight" | "success" | "failure" | "scrubbed" | "unknown";

const BY_STATUS: Record<string, LaunchState> = {
  "go for launch": "go",
  "to be confirmed": "to-be-confirmed",
  "to be determined": "to-be-confirmed",
  "on hold": "hold",
  "launch in flight": "in-flight",
  "launch successful": "success",
  "payload deployed": "success",
  "launch failure": "failure",
  "launch was a partial failure": "failure",
};

/** The category of LL2's [status]. A Launch our scrub rule marked Scrubbed is `scrubbed`, whatever the status says. */
export function launchState(status: string | null, scrubbed: boolean): LaunchState {
  if (scrubbed) return "scrubbed";
  return BY_STATUS[(status ?? "").trim().toLowerCase()] ?? "unknown";
}

const DAY = 86_400_000;

/**
 * The instant at or after which a Launch is overdue (CONTEXT.md): its time and window have passed with no
 * news. Null when it never is: success, failure, scrubbed and in flight, Date TBD, or no Target time. Time is
 * not in a stored body, so the phone compares this with the server's time. A Time TBD Launch is overdue when
 * its Target time's UTC day has ended; otherwise at the later of the Target time and the window end.
 */
export function overdueAfter(
  state: LaunchState,
  targetTime: string | null,
  targetTimePrecision: string | null,
  windowEnd: string | null,
): string | null {
  if (state === "success" || state === "failure" || state === "scrubbed" || state === "in-flight") return null;
  const target = targetTime === null ? NaN : Date.parse(targetTime);
  if (Number.isNaN(target)) return null;
  const { dateTbd, timeTbd } = targetTimeTbd(targetTime, targetTimePrecision);
  if (dateTbd) return null;
  if (timeTbd) return new Date(Math.floor(target / DAY) * DAY + DAY).toISOString();
  const end = windowEnd === null ? NaN : Date.parse(windowEnd);
  return new Date(Number.isNaN(end) ? target : Math.max(target, end)).toISOString();
}
