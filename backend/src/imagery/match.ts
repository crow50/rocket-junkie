// The rule that attaches a picture from NASA's image and video library to a Launch or an Event (#31). Deterministic and never
// fuzzy: a picture is attached only if every condition below holds, and the inputs that matched are recorded in its
// Provenance. Anything else is not attached.
//
//   1. A keyword of the picture equals a name of the Launch or Event, after normalising both sides.
//   2. The picture's date is inside a window around the Launch's Target time or the Event's date.
//   3. The photographer is credited as NASA: the credit starts with "NASA". No credit means no picture, since it cannot be credited.
//   4. It is an image. Video and audio are out of scope.
//
// Terms follow CONTEXT.md.

export const RULE = "nasa-image-match";
/** Raise it when the rule changes, so a Provenance says which rule matched. */
export const RULE_VERSION = "1";
/** The Provenance method: the rule's four conditions. */
export const METHOD = "keyword+window+credit+image";

const DAY = 86_400_000;

/** Lower case with spaces, hyphens and punctuation removed, so "Metop-SG B1" equals "Metop-SGB1". */
export const normalize = (text: string): string => text.toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");

/** Which name, and which form of it, a picture's keyword equalled. */
export type NameForm =
  | "mission-name"
  | "mission-name-without-parenthesis"
  | "mission-name-parenthesis-text"
  | "event-name"
  | "related-mission-name"
  | "related-mission-name-without-parenthesis"
  | "related-mission-name-parenthesis-text";

export interface Name {
  text: string;
  form: NameForm;
}

/** A name shorter than this once normalised is not searched for or matched: it would stand for too many things. */
const MIN_LENGTH = 3;

/**
 * The forms of a mission name that are tried: in full, with a trailing parenthesis removed ("Amazon Leo (LF-04)" is
 * "Amazon Leo"), and the text inside the parenthesis ("Starlink Group 31-3 (Starship Flight 16)" is "Starship Flight 16"),
 * as for the Streams of #9. A form that normalises to what an earlier form did is dropped.
 */
export function missionNames(mission: string | null | undefined, related = false): Name[] {
  const full = (mission ?? "").trim();
  if (full === "") return [];
  const prefix = related ? "related-" : "";
  const out: Name[] = [{ text: full, form: `${prefix}mission-name` as NameForm }];
  const parenthesis = full.match(/^(.*\S)\s*\(([^()]*)\)\s*$/);
  if (parenthesis) {
    out.push({ text: parenthesis[1].trim(), form: `${prefix}mission-name-without-parenthesis` as NameForm });
    out.push({ text: parenthesis[2].trim(), form: `${prefix}mission-name-parenthesis-text` as NameForm });
  }
  return distinct(out);
}

/** An Event's names: its own, in full, then the mission names of the Launches it is about. */
export function eventNames(event: string | null | undefined, relatedMissions: Array<string | null | undefined>): Name[] {
  const own = (event ?? "").trim();
  const names: Name[] = own === "" ? [] : [{ text: own, form: "event-name" }];
  for (const mission of relatedMissions) names.push(...missionNames(mission, true));
  return distinct(names);
}

function distinct(names: Name[]): Name[] {
  const seen = new Set<string>();
  return names.filter((n) => {
    const key = normalize(n.text);
    if (key.length < MIN_LENGTH || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

/** The two sizes we keep of a picture. */
export interface ImageLink {
  href: string;
  rel: string | null;
  width: number | null;
  height: number | null;
}

/** A library item, as far as the rule reads it. */
export interface NasaItem {
  nasaId: string;
  title: string;
  /** ISO 8601 UTC. */
  date: string;
  mediaType: string;
  photographer: string | null;
  center: string | null;
  keywords: string[];
  links: ImageLink[];
}

export interface Window {
  beforeDays: number;
  afterDays: number;
}

/** The time window around an anchor, inclusive of both ends. */
export function windowAround(anchorMs: number, window: Window): { start: string; end: string } {
  return { start: new Date(anchorMs - window.beforeDays * DAY).toISOString(), end: new Date(anchorMs + window.afterDays * DAY).toISOString() };
}

/** What a picture was matched on: the inputs of the rule that held. */
export interface Match {
  item: NasaItem;
  keyword: string;
  name: string;
  nameForm: NameForm;
  windowStart: string;
  windowEnd: string;
  /** The Target time or date the window is around. */
  anchor: string;
  credit: string;
  thumbnail: ImageLink;
  image: ImageLink;
}

export type Verdict = { match: Match } | { excluded: "media-type" | "credit" | "date" | "keyword" | "files" };

/** Largest picture we show: the library's "large" is about 1920 wide, and its original can be 20 MB. */
const MAX_SHOWN_WIDTH = 2048;

/** The sizes to keep: a thumbnail (the library's preview) and the largest picture up to 2048 wide, never the original. */
export function pickSizes(links: ImageLink[]): { thumbnail: ImageLink; image: ImageLink } | null {
  const usable = links.filter((l) => /^https:\/\/[a-z0-9.-]+\.nasa\.gov\//i.test(l.href) && /\.(jpe?g|png)$/i.test(new URL(l.href).pathname));
  if (usable.length === 0) return null;
  const width = (l: ImageLink) => l.width ?? 0;
  const thumbnail = usable.find((l) => l.rel === "preview") ?? [...usable].sort((a, b) => width(a) - width(b))[0];
  const shown = usable.filter((l) => l.rel !== "canonical" && width(l) <= MAX_SHOWN_WIDTH);
  const image = [...shown].sort((a, b) => width(b) - width(a))[0] ?? thumbnail;
  return { thumbnail, image };
}

/** Whether [item] is attached to something with these [names] and this [anchorMs], and on what. */
export function judge(item: NasaItem, names: Name[], anchorMs: number, window: Window): Verdict {
  if (item.mediaType !== "image") return { excluded: "media-type" };
  const credit = (item.photographer ?? "").trim();
  if (!credit.startsWith("NASA")) return { excluded: "credit" };
  const when = Date.parse(item.date);
  const range = windowAround(anchorMs, window);
  if (!Number.isFinite(when) || when < Date.parse(range.start) || when > Date.parse(range.end)) return { excluded: "date" };
  // The first name that a keyword equals wins, so the Provenance is the same whenever the rule is run.
  for (const name of names) {
    const want = normalize(name.text);
    const keyword = item.keywords.find((k) => normalize(k) === want);
    if (keyword === undefined) continue;
    const sizes = pickSizes(item.links);
    if (sizes === null) return { excluded: "files" };
    return { match: { item, keyword, name: name.text, nameForm: name.form, windowStart: range.start, windowEnd: range.end, anchor: new Date(anchorMs).toISOString(), credit, ...sizes } };
  }
  return { excluded: "keyword" };
}

/** The pictures to keep for one Launch or Event: those that match, newest first, at most [max]. */
export function matchAll(items: NasaItem[], names: Name[], anchorMs: number, window: Window, max: number): Match[] {
  const seen = new Set<string>();
  const matches: Match[] = [];
  for (const item of items) {
    if (seen.has(item.nasaId)) continue;
    const verdict = judge(item, names, anchorMs, window);
    if ("match" in verdict) {
      seen.add(item.nasaId);
      matches.push(verdict.match);
    }
  }
  matches.sort((a, b) => (a.item.date === b.item.date ? (a.item.nasaId < b.item.nasaId ? -1 : 1) : a.item.date < b.item.date ? 1 : -1));
  return matches.slice(0, max);
}
