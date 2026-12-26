// Keeps Events in their own tables (issue #28, ADR-0011). The same rules as Launches where they carry over: only
// a Month-or-finer date inside the window is kept (ADR-0005), a Stream is one row per URL, and one LL2 stops
// listing is withdrawn only when the response included the list and was a detailed one (ADR-0006). Replaying a
// response writes nothing.

import { isMonthOrFiner } from "../ll2/precision";
import { SOURCE_NAME } from "../ll2/shape";
import { hiddenReason } from "../streams";
import { detectEventChanges } from "../push/changes";
import type { EventPushChange } from "../push/message";
import { isKnownEventType } from "./groups";
import type { Ll2Event } from "./shape";

const DAY = 86_400_000;

export interface StoreEventsInput {
  db: D1Database;
  events: Ll2Event[];
  /** The clock, in milliseconds. */
  now: number;
  /** The LL2 URL the response came from, for Provenance. */
  sourceUrl: string | null;
  /** True for a response at LL2's detailed level: only then does a Stream or Launch link missing from it count as gone. */
  detailed: boolean;
  /** How far ahead Events are kept, and how far back (the Recent ones), in days. */
  windowDays: number;
  recentDays: number;
  /** Which of an Event's `info_urls` become References (#29): by the Launch rules, plus the Event-only type below. */
  pageRules: PageRules;
}

/** What makes a page worth listing: https, a host that is not social media, and a type on the list. */
export interface PageRules {
  /** The types a page may have, as for Launches (`LL2_REFERENCE_LINK_TYPES`); "Official Press Kit" is allowed for Events as well. */
  linkTypes: string[];
  /** Social media and video hosts, with their subdomains. */
  socialHosts: string[];
}

/** The type only Events list: LL2's press kits are about the Event, not the rocket. */
const EVENT_ONLY_TYPES = ["Official Press Kit"];

export interface StoreEventsReport {
  inserted: number;
  updated: number;
  unchanged: number;
  /** Not kept: a placeholder date (Quarter, Half, Year), an unrecognised precision, or no date at all. */
  notKeptCoarse: number;
  notKeptUnrecognised: number;
  /** Outside the window: stored ones are marked, new ones are not stored. */
  outsideWindow: number;
  /** Event types the group table does not know, counted per Event. */
  unseenTypes: number;
  /** Pages not made References, counted like the Launch ones: not https, a social host, no type, or a type not on the list. */
  pagesNotHttps: number;
  pagesSocial: number;
  pagesUntyped: number;
  pagesUnlistedType: number;
  /** What changed about Events already held and in the window, for the poller to tell phones of once the writes are done (#116). */
  changes: EventPushChange[];
}

const iso = (ms: number) => new Date(ms).toISOString();

interface StoredEvent {
  id: number;
  name: string;
  type_id: string | null;
  type_name: string | null;
  date: string | null;
  date_precision: string | null;
  duration_seconds: number | null;
  location: string | null;
  description: string | null;
  webcast_live: number | null;
  last_updated: string | null;
  in_window: number;
}

const same = (s: StoredEvent, e: Ll2Event, inWindow: number) =>
  s.name === e.name && s.type_id === e.typeId && s.type_name === e.typeName && s.date === e.date &&
  s.date_precision === e.datePrecision && s.duration_seconds === e.durationSeconds && s.location === e.location &&
  s.description === e.description && s.webcast_live === (e.webcastLive === null ? null : Number(e.webcastLive)) &&
  s.last_updated === e.lastUpdated && s.in_window === inWindow;

/** Which stored Events a response's `date` puts inside the window; a null date is outside it. */
function windowOf(date: string | null, now: number, input: StoreEventsInput): "inside" | "outside" {
  if (date === null) return "outside";
  const t = Date.parse(date);
  return t >= now - input.recentDays * DAY && t <= now + input.windowDays * DAY ? "inside" : "outside";
}


interface StoredStream {
  id: number;
  url: string;
  title: string | null;
  publisher: string | null;
  type_id: string | null;
  type_name: string | null;
  priority: number | null;
  language: string | null;
  live: number | null;
  start_time: string | null;
  end_time: string | null;
  withdrawn_at: string | null;
}

interface StoredPage {
  id: number;
  url: string;
  title: string | null;
  type_name: string | null;
  withdrawn_at: string | null;
}

/** The held rows a response's Events touch, loaded once for the whole response (a few queries, however many Events). */
interface Held {
  events: Map<string, StoredEvent>;
  streams: Map<number, Map<string, StoredStream>>;
  pages: Map<number, Map<string, StoredPage>>;
  launches: Map<number, Set<string>>;
}

async function load(db: D1Database, sourceIds: string[]): Promise<Held> {
  const held: Held = { events: new Map(), streams: new Map(), pages: new Map(), launches: new Map() };
  if (sourceIds.length === 0) return held;
  const marks = sourceIds.map(() => "?").join(", ");
  const inSource = `SELECT id FROM event WHERE source_id IN (${marks})`;
  const events = await db.prepare(`SELECT * FROM event WHERE source_id IN (${marks})`).bind(...sourceIds).all<StoredEvent & { source_id: string }>();
  for (const e of events.results) held.events.set(e.source_id, e);
  if (held.events.size === 0) return held;
  const streams = await db.prepare(`SELECT * FROM event_stream WHERE event_id IN (${inSource})`).bind(...sourceIds).all<StoredStream & { event_id: number }>();
  for (const r of streams.results) (held.streams.get(r.event_id) ?? held.streams.set(r.event_id, new Map()).get(r.event_id)!).set(r.url, r);
  const pages = await db.prepare(`SELECT * FROM event_reference WHERE event_id IN (${inSource})`).bind(...sourceIds).all<StoredPage & { event_id: number }>();
  for (const r of pages.results) (held.pages.get(r.event_id) ?? held.pages.set(r.event_id, new Map()).get(r.event_id)!).set(r.url, r);
  const links = await db.prepare(`SELECT event_id, launch_source_id FROM event_launch WHERE event_id IN (${inSource})`).bind(...sourceIds).all<{ event_id: number; launch_source_id: string }>();
  for (const r of links.results) (held.launches.get(r.event_id) ?? held.launches.set(r.event_id, new Set()).get(r.event_id)!).add(r.launch_source_id);
  return held;
}

/** At most this many statements go to D1 in one batch. */
const BATCH = 80;

export async function storeEvents(input: StoreEventsInput): Promise<StoreEventsReport> {
  const { db, events, now, sourceUrl, detailed } = input;
  const report: StoreEventsReport = {
    inserted: 0, updated: 0, unchanged: 0, notKeptCoarse: 0, notKeptUnrecognised: 0, outsideWindow: 0, unseenTypes: 0,
    pagesNotHttps: 0, pagesSocial: 0, pagesUntyped: 0, pagesUnlistedType: 0, changes: [],
  };
  const retrievedAt = iso(now);
  const held = await load(db, events.map((e) => e.id));
  const writes: D1PreparedStatement[] = [];
  const q = (sql: string, ...binds: unknown[]) => writes.push(db.prepare(sql).bind(...binds));

  const seen = new Set<string>();
  for (const e of events) {
    // An Event listed twice in one response is one Event; the first entry stands.
    if (seen.has(e.id)) continue;
    seen.add(e.id);
    if (!isKnownEventType(e.typeName)) report.unseenTypes++;
    const old = held.events.get(e.id);
    const precision = (e.datePrecision ?? "").trim().toLowerCase();
    if (!(e.date !== null && isMonthOrFiner(e.datePrecision))) {
      // A placeholder or unreadable date is never kept; one already held that has become coarser is marked, not deleted.
      if (e.date === null || precision === "") report.notKeptUnrecognised++;
      else if (/^(quarter|half|year|fiscal year|q[1-4]|h[12])\b/.test(precision)) report.notKeptCoarse++;
      else report.notKeptUnrecognised++;
      if (old && old.in_window === 1) q("UPDATE event SET in_window = 0 WHERE id = ?", old.id);
      continue;
    }
    const inWindow = windowOf(e.date, now, input) === "inside" ? 1 : 0;
    if (inWindow === 0) report.outsideWindow++;
    if (!old && inWindow === 0) continue;

    const live = e.webcastLive === null ? null : Number(e.webcastLive);
    // Children name their Event by its LL2 id when it is new in this batch, by its row id when it is held.
    const eventRef = (cols: string, tail: string, ...binds: unknown[]) =>
      old
        ? { sql: `INSERT INTO ${cols} SELECT ?, ${tail}`, binds: [old.id, ...binds] }
        : { sql: `INSERT INTO ${cols} SELECT id, ${tail} FROM event WHERE source_id = ?`, binds: [...binds, e.id] };
    let eventId: number | null = null;
    if (!old) {
      q(
        `INSERT INTO event (source_id, name, type_id, type_name, date, date_precision, duration_seconds, location, description,
           webcast_live, last_updated, in_window, method, retrieved_at, source_url) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        e.id, e.name, e.typeId, e.typeName, e.date, e.datePrecision, e.durationSeconds, e.location, e.description, live, e.lastUpdated, inWindow, "events", retrievedAt, sourceUrl,
      );
      report.inserted++;
    } else {
      eventId = old.id;
      if (same(old, e, inWindow)) {
        report.unchanged++;
      } else {
        q(
          `UPDATE event SET name = ?, type_id = ?, type_name = ?, date = ?, date_precision = ?, duration_seconds = ?, location = ?,
             description = ?, webcast_live = ?, last_updated = ?, in_window = ?, retrieved_at = ?, source_url = ? WHERE id = ?`,
          e.name, e.typeId, e.typeName, e.date, e.datePrecision, e.durationSeconds, e.location, e.description, live, e.lastUpdated, inWindow, retrievedAt, sourceUrl, old.id,
        );
        report.updated++;
        // Only an Event already in the list is news; one that comes into view or leaves it is not.
        if (old.in_window === 1 && inWindow === 1) {
          const kinds = detectEventChanges(
            { date: old.date, datePrecision: old.date_precision, webcastLive: old.webcast_live },
            { date: e.date, datePrecision: e.datePrecision, webcastLive: live },
          );
          if (kinds.length > 0) report.changes.push({ event: { id: old.id, name: e.name, typeName: e.typeName, date: e.date, datePrecision: e.datePrecision }, kinds });
        }
      }
    }

    // Launch links: only a response that lists them says anything; an empty list is an answer.
    if (e.launchIds !== null) {
      const heldLinks = (eventId !== null && held.launches.get(eventId)) || new Set<string>();
      const wanted = new Set(e.launchIds);
      for (const lid of wanted) {
        if (heldLinks.has(lid)) continue;
        const r = eventRef("event_launch (event_id, launch_source_id)", "?", lid);
        q(r.sql, ...r.binds);
      }
      for (const lid of heldLinks) if (!wanted.has(lid)) q("DELETE FROM event_launch WHERE event_id = ? AND launch_source_id = ?", eventId, lid);
    }

    // Streams. A URL listed twice is one Stream; the first entry stands.
    if (e.streams !== null) {
      const heldStreams = (eventId !== null && held.streams.get(eventId)) || new Map<string, StoredStream>();
      const byUrl = new Map<string, (typeof e.streams)[number]>();
      for (const s of e.streams) if (!byUrl.has(s.url)) byUrl.set(s.url, s);
      for (const s of byUrl.values()) {
        const sl = s.live === null ? null : Number(s.live);
        const prev = heldStreams.get(s.url);
        if (!prev) {
          const r = eventRef(
            "event_stream (event_id, url, title, publisher, type_id, type_name, priority, language, live, start_time, end_time, hidden_reason, retrieved_at)",
            "?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?",
            s.url, s.title, s.publisher, s.typeId, s.typeName, s.priority, s.language, sl, s.startTime, s.endTime, hiddenReason(s.url), retrievedAt,
          );
          q(r.sql, ...r.binds);
        } else if (
          prev.title !== s.title || prev.publisher !== s.publisher || prev.type_id !== s.typeId || prev.type_name !== s.typeName ||
          prev.priority !== s.priority || prev.language !== s.language || prev.live !== sl || prev.start_time !== s.startTime ||
          prev.end_time !== s.endTime || prev.withdrawn_at !== null
        ) {
          q(
            `UPDATE event_stream SET title = ?, publisher = ?, type_id = ?, type_name = ?, priority = ?, language = ?, live = ?, start_time = ?,
               end_time = ?, retrieved_at = ?, withdrawn_at = NULL WHERE id = ?`,
            s.title, s.publisher, s.typeId, s.typeName, s.priority, s.language, sl, s.startTime, s.endTime, retrievedAt, prev.id,
          );
        }
      }
      // Only a detailed response's list is complete enough to say a Stream is gone (ADR-0006).
      if (detailed) {
        for (const [url, prev] of heldStreams) {
          if (prev.withdrawn_at === null && !byUrl.has(url)) q("UPDATE event_stream SET withdrawn_at = ? WHERE id = ?", retrievedAt, prev.id);
        }
      }
    }

    // Pages, the same way, once the rules have chosen which are worth listing.
    if (e.pages !== null) {
      const heldPages = (eventId !== null && held.pages.get(eventId)) || new Map<string, StoredPage>();
      const byUrl = new Map<string, (typeof e.pages)[number]>();
      for (const p of e.pages) {
        if (byUrl.has(p.url)) continue;
        const why = pageRefusal(p, input.pageRules);
        if (why !== null) {
          report[why]++;
          continue;
        }
        byUrl.set(p.url, p);
      }
      for (const p of byUrl.values()) {
        const prev = heldPages.get(p.url);
        if (!prev) {
          const r = eventRef("event_reference (event_id, url, title, type_name, retrieved_at)", "?, ?, ?, ?", p.url, p.title, p.typeName, retrievedAt);
          q(r.sql, ...r.binds);
        } else if (prev.title !== p.title || prev.type_name !== p.typeName || prev.withdrawn_at !== null) {
          q("UPDATE event_reference SET title = ?, type_name = ?, retrieved_at = ?, withdrawn_at = NULL WHERE id = ?", p.title, p.typeName, retrievedAt, prev.id);
        }
      }
      if (detailed) {
        for (const [url, prev] of heldPages) {
          if (prev.withdrawn_at === null && !byUrl.has(url)) q("UPDATE event_reference SET withdrawn_at = ? WHERE id = ?", retrievedAt, prev.id);
        }
      }
    }
  }
  for (let i = 0; i < writes.length; i += BATCH) await db.batch(writes.slice(i, i + BATCH));
  return report;
}

/** Why a page is not listed, or null when it is. Counted, so the owner can add a type to the setting. */
function pageRefusal(p: { url: string; typeName: string | null }, rules: PageRules): "pagesNotHttps" | "pagesSocial" | "pagesUntyped" | "pagesUnlistedType" | null {
  const url = new URL(p.url);
  if (url.protocol !== "https:") return "pagesNotHttps";
  const host = url.hostname.toLowerCase();
  if (rules.socialHosts.some((h) => host === h || host.endsWith(`.${h}`))) return "pagesSocial";
  if (p.typeName === null) return "pagesUntyped";
  if (![...rules.linkTypes, ...EVENT_ONLY_TYPES].includes(p.typeName)) return "pagesUnlistedType";
  return null;
}

/** For callers that record where the facts came from. */
export const EVENT_SOURCE = SOURCE_NAME;
