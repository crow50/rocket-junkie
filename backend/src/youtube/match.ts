// The rule that attaches a third-party YouTube broadcast to a Launch (#9, docs/research/third-party-streams.md). Deterministic and never
// fuzzy: a video is attached only if every condition holds, and the inputs that matched go in its Provenance. Anything else stays
// Unverified and hidden. Terms follow CONTEXT.md.
//
//   1. The video's channel is on the allowlist.
//   2. Its start (the scheduled start, or the actual start once live; never the feed's published time) is inside a window around the
//      Launch's Target time: by default from 8 hours before to 1 hour after.
//   3. A name signal in its title or description, after normalising both sides (lower case, no spaces, hyphens or punctuation): the
//      Launch's mission name in full, with a trailing parenthesis removed, or the text inside the parenthesis; or a UTC liftoff time
//      stated in the description within 10 minutes of the Target time. The pad name alone is never a signal.
//   4. It does not fit two Launches: a video that does is attached to neither.

import type { Channel, YoutubeSettings } from "./settings";

export const RULE = "stream-match";
/** Raise it when the rule changes, so a Provenance says which rule matched. */
export const RULE_VERSION = "1";
export const METHOD = "channel+window+name-signal";

const HOUR = 3_600_000;
const MINUTE = 60_000;

export type NameForm = "mission-name" | "mission-name-without-parenthesis" | "mission-name-parenthesis-text";
export type Signal = "mission-name-in-title" | "mission-name-in-description" | "liftoff-time-in-description";

/** Lower case with spaces, hyphens and punctuation removed, so "Metop-SG B1" equals "Metop-SGB1". */
export const normalize = (text: string): string => text.toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");

/** A name shorter than this once normalised stands for too many things to be a signal. */
const MIN_LENGTH = 4;

/** The three forms of a mission name that are tried, as in #31: in full, with a trailing parenthesis removed, and the text inside it. */
export function nameForms(mission: string | null | undefined): Array<{ form: NameForm; text: string }> {
  const full = (mission ?? "").trim();
  if (full === "") return [];
  const forms: Array<{ form: NameForm; text: string }> = [{ form: "mission-name", text: full }];
  const parenthesis = full.match(/^(.*\S)\s*\(([^()]*)\)\s*$/);
  if (parenthesis) {
    forms.push({ form: "mission-name-without-parenthesis", text: parenthesis[1].trim() });
    forms.push({ form: "mission-name-parenthesis-text", text: parenthesis[2].trim() });
  }
  const seen = new Set<string>();
  return forms.filter((f) => {
    const key = normalize(f.text);
    if (key.length < MIN_LENGTH || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

/** The UTC times of day a description states ("(1118 UTC)", "11:18 UTC"), as hours and minutes. */
export function statedTimes(description: string): Array<{ hour: number; minute: number }> {
  const out: Array<{ hour: number; minute: number }> = [];
  for (const m of description.matchAll(/(?<![\d:])(\d{1,2}):?(\d{2})\s*UTC\b/gi)) {
    const hour = Number(m[1]);
    const minute = Number(m[2]);
    if (hour <= 23 && minute <= 59) out.push({ hour, minute });
  }
  return out;
}

/** The stated time, as a moment, that is within [toleranceMs] of [targetMs] (the day is the Target time's, or the one either side of it). */
export function statedLiftoffNear(description: string, targetMs: number, toleranceMs: number): number | null {
  const day = new Date(targetMs);
  for (const { hour, minute } of statedTimes(description)) {
    for (const offset of [0, -1, 1]) {
      const at = Date.UTC(day.getUTCFullYear(), day.getUTCMonth(), day.getUTCDate() + offset, hour, minute);
      if (Math.abs(at - targetMs) <= toleranceMs) return at;
    }
  }
  return null;
}

export interface LaunchCandidate {
  id: number;
  /** The Launch's provenance entity, which a Derived Stream is derived from. */
  entityId: number;
  missionName: string | null;
  /** The Target time, ISO 8601. The Launch has an hour-or-better precision. */
  targetTime: string;
}

/** What a check of the video said, as far as the rule reads it. */
export interface VideoFacts {
  videoId: string;
  channelId: string;
  title: string | null;
  description: string | null;
  scheduledStart: string | null;
  actualStart: string | null;
}

/** What matched: the inputs of the rule that held, in our own terms, never YouTube's text. */
export interface MatchInputs {
  channelId: string;
  channelName: string;
  videoId: string;
  startTime: string;
  windowStart: string;
  windowEnd: string;
  signal: Signal;
  /** The form of the mission name that was found, or null for a stated liftoff time. */
  nameForm: NameForm | null;
  /** That form of the Launch's mission name. */
  name: string | null;
  /** The liftoff time the description stated, for that signal. */
  statedLiftoff: string | null;
}

export type NoMatch = "channel-not-allowed" | "no-start" | "outside-window" | "no-name-signal";
export type Verdict =
  | { kind: "match"; launch: LaunchCandidate; inputs: MatchInputs }
  | { kind: "none"; reason: NoMatch }
  | { kind: "ambiguous"; launchIds: number[] };

type Rule = Pick<YoutubeSettings, "windowBeforeHours" | "windowAfterHours" | "liftoffToleranceMinutes">;

/** The video's start for the window: the actual start once live, else the scheduled one. The feed's published time is never used. */
export const startOf = (v: Pick<VideoFacts, "scheduledStart" | "actualStart">): string | null => v.actualStart ?? v.scheduledStart;

/** The signal in [video] for [launch], or null. The title is looked at before the description, and the forms in order. */
function signalFor(video: VideoFacts, launch: LaunchCandidate, rule: Rule): Pick<MatchInputs, "signal" | "nameForm" | "name" | "statedLiftoff"> | null {
  const title = normalize(video.title ?? "");
  const description = normalize(video.description ?? "");
  const forms = nameForms(launch.missionName);
  for (const f of forms) {
    if (title.includes(normalize(f.text))) return { signal: "mission-name-in-title", nameForm: f.form, name: f.text, statedLiftoff: null };
  }
  for (const f of forms) {
    if (description.includes(normalize(f.text))) return { signal: "mission-name-in-description", nameForm: f.form, name: f.text, statedLiftoff: null };
  }
  const stated = statedLiftoffNear(video.description ?? "", Date.parse(launch.targetTime), rule.liftoffToleranceMinutes * MINUTE);
  if (stated !== null) return { signal: "liftoff-time-in-description", nameForm: null, name: null, statedLiftoff: new Date(stated).toISOString() };
  return null;
}

/** Applies the rule to one video against the Launches that could be its own. */
export function decide(video: VideoFacts, channels: Channel[], launches: LaunchCandidate[], rule: Rule): Verdict {
  const channel = channels.find((c) => c.id === video.channelId);
  if (!channel) return { kind: "none", reason: "channel-not-allowed" };
  const start = startOf(video);
  if (start === null) return { kind: "none", reason: "no-start" };
  const startMs = Date.parse(start);
  let inWindow = false;
  const fits: Array<{ launch: LaunchCandidate; inputs: MatchInputs }> = [];
  for (const launch of launches) {
    const target = Date.parse(launch.targetTime);
    const windowStart = target - rule.windowBeforeHours * HOUR;
    const windowEnd = target + rule.windowAfterHours * HOUR;
    if (startMs < windowStart || startMs > windowEnd) continue;
    inWindow = true;
    const signal = signalFor(video, launch, rule);
    if (signal === null) continue;
    fits.push({
      launch,
      inputs: {
        channelId: channel.id,
        channelName: channel.name,
        videoId: video.videoId,
        startTime: new Date(startMs).toISOString(),
        windowStart: new Date(windowStart).toISOString(),
        windowEnd: new Date(windowEnd).toISOString(),
        ...signal,
      },
    });
  }
  if (fits.length === 1) return { kind: "match", ...fits[0] };
  if (fits.length > 1) return { kind: "ambiguous", launchIds: fits.map((f) => f.launch.id) };
  return { kind: "none", reason: inWindow ? "no-name-signal" : "outside-window" };
}
