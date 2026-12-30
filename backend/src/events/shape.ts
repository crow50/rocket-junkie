// An Event as Launch Library 2 gives it (`events/upcoming`, `events/previous`), read defensively: anything we
// cannot trust makes the Event unreadable, and one unreadable Event never hides the rest (as for Launches).

import { id, isoDurationSeconds, isObj, str, streamList, time, webUrl, type Ll2Stream } from "../ll2/shape";

/** An ISO 8601 duration such as "PT1H23M15S" in whole seconds, or null for anything else (#223). */
export const durationSeconds = isoDurationSeconds;

const HOUR_MS = 3_600_000;

/**
 * When a held Event ages out of the list (ms since epoch), or null when it has no valid date:
 * an Event stays until its date, its duration, and `recentHours` have all passed (#220).
 */
export function eventLeavesAt(date: string | null, durationSec: number | null, recentHours: number): number | null {
  if (date === null) return null;
  const at = Date.parse(date);
  if (Number.isNaN(at)) return null;
  return at + (durationSec ?? 0) * 1000 + recentHours * HOUR_MS;
}

export interface Ll2Event {
  id: string;
  name: string;
  typeId: string | null;
  typeName: string | null;
  /** ISO 8601, or null when LL2 gives none. */
  date: string | null;
  datePrecision: string | null;
  durationSeconds: number | null;
  location: string | null;
  description: string | null;
  webcastLive: boolean | null;
  lastUpdated: string | null;
  /** LL2's ids of the Launches it says this Event is about; null when the response does not say (normal level). */
  launchIds: string[] | null;
  /** The listed Streams; null when the response carries no list at all. */
  streams: Ll2Stream[] | null;
  /** Pages from `info_urls`; null when the response carries none. */
  pages: Ll2Page[] | null;
}

export interface Ll2Page {
  url: string;
  title: string | null;
  typeName: string | null;
}

function pages(raw: Record<string, unknown>): Ll2Page[] | null {
  if (!Array.isArray(raw.info_urls)) return null;
  const out: Ll2Page[] = [];
  for (const v of raw.info_urls) {
    if (!isObj(v)) continue;
    const url = webUrl(v.url);
    if (url) out.push({ url, title: str(v.title), typeName: isObj(v.type) ? str(v.type.name) : null });
  }
  return out;
}

/** The Event, or null if its shape is not one we can trust. */
export function validateEvent(v: unknown): Ll2Event | null {
  if (!isObj(v)) return null;
  const eventId = id(v.id);
  const name = str(v.name);
  if (!eventId || !name) return null;
  const date = time(v.date);
  const lastUpdated = time(v.last_updated);
  if (date === undefined || lastUpdated === undefined) return null;

  let datePrecision: string | null = null;
  if (v.date_precision !== null && v.date_precision !== undefined) {
    if (!isObj(v.date_precision)) return null;
    datePrecision = str(v.date_precision.name);
  }
  const type = isObj(v.type) ? v.type : {};
  let launchIds: string[] | null = null;
  if (Array.isArray(v.launches)) {
    launchIds = v.launches.flatMap((l) => (isObj(l) && str(l.id) ? [str(l.id)!] : []));
  }
  return {
    id: eventId,
    name,
    typeId: id(type.id),
    typeName: str(type.name),
    date,
    datePrecision,
    durationSeconds: durationSeconds(v.duration),
    location: str(v.location),
    description: str(v.description),
    webcastLive: typeof v.webcast_live === "boolean" ? v.webcast_live : null,
    lastUpdated,
    launchIds,
    streams: streamList(v),
    pages: pages(v),
  };
}
