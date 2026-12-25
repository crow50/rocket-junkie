// Keeps Events in their own tables (issue #28, ADR-0011). The same rules as Launches where they carry over: only
// a Month-or-finer date inside the window is kept (ADR-0005), a Stream is one row per URL, and one LL2 stops
// listing is withdrawn only when the response included the list and was a detailed one (ADR-0006). Replaying a
// response writes nothing.

import { isMonthOrFiner } from "../ll2/precision";
import { SOURCE_NAME } from "../ll2/shape";
import { hiddenReason } from "../streams";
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
}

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

export async function storeEvents(input: StoreEventsInput): Promise<StoreEventsReport> {
  const { db, events, now, sourceUrl, detailed } = input;
  const report: StoreEventsReport = { inserted: 0, updated: 0, unchanged: 0, notKeptCoarse: 0, notKeptUnrecognised: 0, outsideWindow: 0, unseenTypes: 0 };
  const retrievedAt = iso(now);

  for (const e of events) {
    if (!isKnownEventType(e.typeName)) report.unseenTypes++;
    const held = await db.prepare("SELECT * FROM event WHERE source_id = ?").bind(e.id).first<StoredEvent>();
    const precision = (e.datePrecision ?? "").trim().toLowerCase();
    const kept = e.date !== null && isMonthOrFiner(e.datePrecision);
    if (!kept) {
      // A placeholder or unreadable date is never kept; one already held that has become coarser is marked, not deleted.
      if (e.date === null || precision === "") report.notKeptUnrecognised++;
      else if (/^(quarter|half|year|fiscal year|q[1-4]|h[12])\b/.test(precision)) report.notKeptCoarse++;
      else report.notKeptUnrecognised++;
      if (held && held.in_window === 1) await db.prepare("UPDATE event SET in_window = 0 WHERE id = ?").bind(held.id).run();
      continue;
    }
    const inWindow = windowOf(e.date, now, input) === "inside" ? 1 : 0;
    if (inWindow === 0) report.outsideWindow++;
    if (!held && inWindow === 0) continue;

    let eventId: number;
    if (!held) {
      const row = await db
        .prepare(
          `INSERT INTO event (source_id, name, type_id, type_name, date, date_precision, duration_seconds, location, description,
             webcast_live, last_updated, in_window, method, retrieved_at, source_url)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id`,
        )
        .bind(e.id, e.name, e.typeId, e.typeName, e.date, e.datePrecision, e.durationSeconds, e.location, e.description,
          e.webcastLive === null ? null : Number(e.webcastLive), e.lastUpdated, inWindow, "events", retrievedAt, sourceUrl)
        .first<{ id: number }>();
      eventId = row!.id;
      report.inserted++;
    } else {
      eventId = held.id;
      if (same(held, e, inWindow)) {
        report.unchanged++;
      } else {
        await db
          .prepare(
            `UPDATE event SET name = ?, type_id = ?, type_name = ?, date = ?, date_precision = ?, duration_seconds = ?, location = ?,
               description = ?, webcast_live = ?, last_updated = ?, in_window = ?, retrieved_at = ?, source_url = ? WHERE id = ?`,
          )
          .bind(e.name, e.typeId, e.typeName, e.date, e.datePrecision, e.durationSeconds, e.location, e.description,
            e.webcastLive === null ? null : Number(e.webcastLive), e.lastUpdated, inWindow, retrievedAt, sourceUrl, eventId)
          .run();
        report.updated++;
      }
    }
    await storeLaunchLinks(db, eventId, e.launchIds);
    await storeStreams(db, eventId, e, retrievedAt, detailed);
    await storePages(db, eventId, e, retrievedAt, detailed);
  }
  return report;
}

/** The Launches LL2 says an Event is about. Only a response that lists them (detailed) says anything; an empty list is an answer. */
async function storeLaunchLinks(db: D1Database, eventId: number, ids: string[] | null) {
  if (ids === null) return;
  const { results } = await db.prepare("SELECT launch_source_id FROM event_launch WHERE event_id = ?").bind(eventId).all<{ launch_source_id: string }>();
  const held = new Set(results.map((r) => r.launch_source_id));
  const wanted = new Set(ids);
  for (const id of wanted) {
    if (!held.has(id)) await db.prepare("INSERT INTO event_launch (event_id, launch_source_id) VALUES (?, ?)").bind(eventId, id).run();
  }
  for (const id of held) {
    if (!wanted.has(id)) await db.prepare("DELETE FROM event_launch WHERE event_id = ? AND launch_source_id = ?").bind(eventId, id).run();
  }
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

async function storeStreams(db: D1Database, eventId: number, e: Ll2Event, retrievedAt: string, detailed: boolean) {
  if (e.streams === null) return;
  const { results } = await db.prepare("SELECT * FROM event_stream WHERE event_id = ?").bind(eventId).all<StoredStream>();
  const held = new Map(results.map((r) => [r.url, r]));
  // A URL listed twice is one Stream; the first entry stands.
  const byUrl = new Map<string, (typeof e.streams)[number]>();
  for (const s of e.streams) if (!byUrl.has(s.url)) byUrl.set(s.url, s);
  for (const s of byUrl.values()) {
    const live = s.live === null ? null : Number(s.live);
    const old = held.get(s.url);
    if (!old) {
      await db
        .prepare(
          `INSERT INTO event_stream (event_id, url, title, publisher, type_id, type_name, priority, language, live, start_time, end_time, hidden_reason, retrieved_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        )
        .bind(eventId, s.url, s.title, s.publisher, s.typeId, s.typeName, s.priority, s.language, live, s.startTime, s.endTime, hiddenReason(s.url), retrievedAt)
        .run();
      continue;
    }
    const changed =
      old.title !== s.title || old.publisher !== s.publisher || old.type_id !== s.typeId || old.type_name !== s.typeName ||
      old.priority !== s.priority || old.language !== s.language || old.live !== live || old.start_time !== s.startTime ||
      old.end_time !== s.endTime || old.withdrawn_at !== null;
    if (changed) {
      await db
        .prepare(
          `UPDATE event_stream SET title = ?, publisher = ?, type_id = ?, type_name = ?, priority = ?, language = ?, live = ?, start_time = ?,
             end_time = ?, retrieved_at = ?, withdrawn_at = NULL WHERE id = ?`,
        )
        .bind(s.title, s.publisher, s.typeId, s.typeName, s.priority, s.language, live, s.startTime, s.endTime, retrievedAt, old.id)
        .run();
    }
  }
  // Only a detailed response's list is complete enough to say a Stream is gone (ADR-0006).
  if (!detailed) return;
  for (const [url, old] of held) {
    if (old.withdrawn_at === null && !byUrl.has(url)) {
      await db.prepare("UPDATE event_stream SET withdrawn_at = ? WHERE id = ?").bind(retrievedAt, old.id).run();
    }
  }
}

interface StoredPage {
  id: number;
  url: string;
  title: string | null;
  type_name: string | null;
  withdrawn_at: string | null;
}

async function storePages(db: D1Database, eventId: number, e: Ll2Event, retrievedAt: string, detailed: boolean) {
  if (e.pages === null) return;
  const { results } = await db.prepare("SELECT * FROM event_reference WHERE event_id = ?").bind(eventId).all<StoredPage>();
  const held = new Map(results.map((r) => [r.url, r]));
  const byUrl = new Map<string, (typeof e.pages)[number]>();
  for (const p of e.pages) if (!byUrl.has(p.url)) byUrl.set(p.url, p);
  for (const p of byUrl.values()) {
    const old = held.get(p.url);
    if (!old) {
      await db.prepare("INSERT INTO event_reference (event_id, url, title, type_name, retrieved_at) VALUES (?, ?, ?, ?, ?)").bind(eventId, p.url, p.title, p.typeName, retrievedAt).run();
    } else if (old.title !== p.title || old.type_name !== p.typeName || old.withdrawn_at !== null) {
      await db.prepare("UPDATE event_reference SET title = ?, type_name = ?, retrieved_at = ?, withdrawn_at = NULL WHERE id = ?").bind(p.title, p.typeName, retrievedAt, old.id).run();
    }
  }
  if (!detailed) return;
  for (const [url, old] of held) {
    if (old.withdrawn_at === null && !byUrl.has(url)) {
      await db.prepare("UPDATE event_reference SET withdrawn_at = ? WHERE id = ?").bind(retrievedAt, old.id).run();
    }
  }
}

/** For callers that record where the facts came from. */
export const EVENT_SOURCE = SOURCE_NAME;
