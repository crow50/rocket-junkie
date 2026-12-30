// The read API's view of Events (#28, ADR-0011). Like Launches it reads straight from D1 in a fixed number of
// queries, whatever the number of Events, and is served from the stored copies of src/api/read-cache.ts.

import { eventGroup } from "../events/groups";
import { imagesFor } from "./images";
import { liveLaunchSql } from "../launch-queries";
import { targetTimeTbd } from "../ll2/precision";
import { SOURCE_NAME } from "../ll2/shape";
import { playbackKind, rankStreams, type StreamRanking } from "../streams";

interface EventRow {
  id: number;
  source_id: string;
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
  method: string;
  retrieved_at: string;
  source_url: string | null;
}

interface StreamRow {
  id: number;
  event_id: number;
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
  hidden_reason: string | null;
  retrieved_at: string;
}

interface ReferenceRow {
  id: number;
  event_id: number;
  url: string;
  title: string | null;
  type_name: string | null;
  retrieved_at: string;
}

/** Which Events a read covers, as SQL usable as `event.id IN (...)` with its bound values. */
interface Scope {
  sql: string;
  binds: number[];
}

/** Held Events inside the window; the list narrows them further by the clock (a Recent Event stays a while after it ends). */
const IN_WINDOW: Scope = { sql: "SELECT id FROM event WHERE in_window = 1", binds: [] };

/** Always Asserted, by Launch Library 2: the same shape as a Launch's summary (docs/api.md). */
const provenance = (method: string, retrievedAt: string, sourceUrl: string | null) => ({
  class: "Asserted",
  agent: { kind: "source", name: SOURCE_NAME, version: null },
  method,
  retrievedAt,
  sourceUrl,
});

function streamJson(r: StreamRow, source: EventRow) {
  return {
    id: String(r.id),
    url: r.url,
    title: r.title,
    publisher: r.publisher,
    ll2Type: r.type_name === null ? null : { id: r.type_id, name: r.type_name },
    language: r.language,
    playbackKind: playbackKind(r.url),
    hidden: r.hidden_reason !== null,
    hiddenReason: r.hidden_reason,
    // LL2's per-Stream flag counts only while the Event's webcast is on.
    live: source.webcast_live === 1 && r.live === 1,
    startTime: r.start_time,
    endTime: r.end_time,
    provenance: provenance("vid_urls", r.retrieved_at, source.source_url),
  };
}

function toJson(
  r: EventRow,
  streams: StreamRow[],
  references: ReferenceRow[],
  launchIds: string[],
  ranking: StreamRanking,
) {
  const json = streams.map((row) => ({ row, json: streamJson(row, r) }));
  const ranked = rankStreams(
    json.map(({ row, json: j }) => ({ j, typeName: row.type_name, publisher: row.publisher, priority: row.priority, live: j.live, startTime: row.start_time })),
    ranking,
  ).map((s) => s.j);
  return {
    id: String(r.id),
    name: r.name,
    type: r.type_name === null ? null : { id: r.type_id, name: r.type_name },
    // Which of the list's views it belongs in, from one tested table (src/events/groups.ts).
    group: eventGroup(r.type_name),
    date: r.date,
    datePrecision: r.date_precision,
    ...targetTimeTbd(r.date, r.date_precision),
    durationSeconds: r.duration_seconds,
    location: r.location,
    description: r.description,
    webcastLive: r.webcast_live === null ? null : r.webcast_live === 1,
    lastUpdated: r.last_updated,
    // The Launches LL2 says it is about, as far as we hold them.
    launchIds,
    streams: ranked,
    references: references.map((x) => ({
      id: String(x.id),
      url: x.url,
      title: x.title,
      typeName: x.type_name,
      provenance: provenance("info_urls", x.retrieved_at, r.source_url),
    })),
    provenance: provenance(r.method, r.retrieved_at, r.source_url),
  };
}

const group = <T extends { event_id: number }>(rows: T[]) => {
  const out = new Map<number, T[]>();
  for (const r of rows) out.set(r.event_id, [...(out.get(r.event_id) ?? []), r]);
  return out;
};

async function events(db: D1Database, scope: Scope, ranking: StreamRanking, keep: (r: EventRow) => boolean) {
  const { results } = await db
    .prepare(`SELECT * FROM event WHERE id IN (${scope.sql}) ORDER BY date, id`)
    .bind(...scope.binds)
    .all<EventRow>();
  const rows = results.filter(keep);
  if (rows.length === 0) return [];
  const streams = group(
    (await db.prepare(`SELECT * FROM event_stream WHERE withdrawn_at IS NULL AND event_id IN (${scope.sql}) ORDER BY id`).bind(...scope.binds).all<StreamRow>()).results,
  );
  const references = group(
    (await db.prepare(`SELECT * FROM event_reference WHERE withdrawn_at IS NULL AND event_id IN (${scope.sql}) ORDER BY id`).bind(...scope.binds).all<ReferenceRow>()).results,
  );
  // Resolved to the live try of each Launch we hold; a Launch we do not hold is left out.
  const links = (
    await db
      .prepare(
        `SELECT el.event_id, l.id AS launch_id FROM event_launch el
         JOIN launch l ON l.source_id = el.launch_source_id AND ${liveLaunchSql("l")}
         WHERE el.event_id IN (${scope.sql}) ORDER BY l.id`,
      )
      .bind(...scope.binds)
      .all<{ event_id: number; launch_id: number }>()
  ).results;
  const launches = new Map<number, string[]>();
  for (const l of links) launches.set(l.event_id, [...(launches.get(l.event_id) ?? []), String(l.launch_id)]);
  return rows.map((r) => toJson(r, streams.get(r.id) ?? [], references.get(r.id) ?? [], launches.get(r.id) ?? [], ranking));
}

/**
 * Whether the list still shows an Event at [now]: an Event that has taken place stays until its date, its duration
 * and [recentHours] have passed. The poller makes the stored copies out of date when one leaves.
 */
export function listedAt(now: number, recentHours: number) {
  return (r: EventRow): boolean => {
    if (r.date === null) return false;
    const end = Date.parse(r.date) + (r.duration_seconds ?? 0) * 1000;
    return end + recentHours * 3_600_000 >= now;
  };
}

/** The `events` of `GET /events`: Events inside the window that have not aged out, in date order. */
export const listedEvents = (db: D1Database, ranking: StreamRanking, now: number, recentHours: number) =>
  events(db, IN_WINDOW, ranking, listedAt(now, recentHours));

/** The `event` of `GET /events/:id`, with its `images`, or null when there is no such Event. */
export async function eventById(db: D1Database, id: number, ranking: StreamRanking) {
  const [event] = await events(db, { sql: "SELECT id FROM event WHERE id = ?", binds: [id] }, ranking, () => true);
  // Pictures are on the Event's own page only, not in the list (#31).
  return event ? { ...event, images: await imagesFor(db, "event", id) } : null;
}
