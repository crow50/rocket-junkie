// Keeps `nasa_image` and `image_match` current for the Launches and Events that NASA pictures may exist for (#31).
//
// When a Launch or an Event has a name and its time is within 14 days, the library is searched by the name; the search is
// repeated about 24 hours before and then daily for 7 days after, since pictures arrive around and after the event. One small
// read per tick says whether anything is due (as the weather job does, ADR-0007). A search that fails changes nothing stored
// and is retried with a growing delay; a day's library requests are capped.

import { targetTimeTbd } from "../ll2/precision";
import { METHOD, RULE, RULE_VERSION, eventNames, matchAll, missionNames, type Match, type NasaItem, type Name, type Window } from "./match";
import { libraryUrl, search } from "./nasa";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
const NEXT_DUE = "nasa_next_due";
const FAILURES = "nasa_failures";
const REQUESTS = "nasa_requests";

export interface ImagerySettings {
  enabled: boolean;
  /** The first search is made when the time is this many days away. */
  horizonDays: number;
  /** The second is made this many hours before it. */
  leadHours: number;
  /** Then a search a day for this many days after it. */
  afterDays: number;
  /** The window a picture's date must fall in, around the time. */
  window: Window;
  /** At most this many pictures are kept for one Launch or Event, newest first. */
  maxPerSubject: number;
  /** Library requests a day, over everything. */
  dailyRequests: number;
  /** Launches and Events searched in one tick, so a tick stays inside the Worker's subrequest limit. */
  perTick: number;
  userAgent: string;
}

/** From the Worker's environment. Off with NASA_IMAGES="off". */
export function imagerySettings(env: Record<string, unknown>): ImagerySettings {
  const text = (k: string) => (typeof env[k] === "string" ? (env[k] as string) : "");
  const number = (k: string, fallback: number) => {
    const n = Number(text(k));
    return text(k) !== "" && Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
  };
  return {
    enabled: text("NASA_IMAGES").toLowerCase() !== "off",
    horizonDays: number("NASA_IMAGES_HORIZON_DAYS", 14),
    leadHours: number("NASA_IMAGES_LEAD_HOURS", 24),
    afterDays: number("NASA_IMAGES_AFTER_DAYS", 7),
    window: { beforeDays: number("NASA_IMAGES_WINDOW_BEFORE_DAYS", 60), afterDays: number("NASA_IMAGES_WINDOW_AFTER_DAYS", 14) },
    maxPerSubject: number("NASA_IMAGES_MAX", 12),
    dailyRequests: number("NASA_IMAGES_DAILY_REQUESTS", 100),
    perTick: number("NASA_IMAGES_PER_TICK", 2),
    userAgent: `${text("APP_NAME") || "RocketJunkie"}/${text("VERSION") || "dev"} (${text("CONTACT_URL")})`,
  };
}

/** The times, in order, at which a search of a subject with this [anchor] time is due. */
export function searchPoints(anchorMs: number, s: Pick<ImagerySettings, "horizonDays" | "leadHours" | "afterDays">): number[] {
  const points = [anchorMs - s.horizonDays * DAY, anchorMs - s.leadHours * HOUR];
  for (let day = 1; day <= s.afterDays; day++) points.push(anchorMs + day * DAY);
  return points.filter((p, i) => i === 0 || p > points[i - 1]);
}

/** Whether a search is due: a point of the schedule has passed since the last search (or there has been none). */
export function isDue(anchorMs: number, lastMs: number | null, nowMs: number, s: Parameters<typeof searchPoints>[1]): boolean {
  const passed = searchPoints(anchorMs, s).filter((p) => p <= nowMs);
  if (passed.length === 0) return false;
  return lastMs === null || lastMs < passed[passed.length - 1];
}

/** The first point of the schedule after [nowMs], or null when there is none. */
export function nextPoint(anchorMs: number, nowMs: number, s: Parameters<typeof searchPoints>[1]): number | null {
  return searchPoints(anchorMs, s).find((p) => p > nowMs) ?? null;
}

export interface Subject {
  type: "launch" | "event";
  id: number;
  anchor: string;
  names: Name[];
  fetchedAt: string | null;
}

/**
 * The Launches and Events whose time is inside the schedule's span, with the names to look for. A Launch is its live try only
 * (ADR-0004) and needs a mission name and a day; an Event needs a name and a day, and also looks for the missions of the
 * Launches it is about.
 */
export async function subjectsFor(db: D1Database, nowMs: number, s: Pick<ImagerySettings, "horizonDays" | "afterDays">): Promise<Subject[]> {
  const from = new Date(nowMs - (s.afterDays + 1) * DAY).toISOString();
  const to = new Date(nowMs + s.horizonDays * DAY).toISOString();
  const launches = await db
    .prepare(
      `SELECT l.id, l.target_time, l.target_time_precision, l.mission_name, f.fetched_at
       FROM launch l
       JOIN prov_entity e ON e.id = l.entity_id AND e.class != 'Unverified'
       LEFT JOIN image_fetch f ON f.subject_type = 'launch' AND f.subject_id = l.id
       WHERE l.id = (SELECT MAX(id) FROM launch WHERE source_id = l.source_id)
         AND l.mission_name IS NOT NULL AND l.target_time IS NOT NULL AND l.target_time >= ? AND l.target_time <= ?`,
    )
    .bind(from, to)
    .all<{ id: number; target_time: string; target_time_precision: string | null; mission_name: string; fetched_at: string | null }>();
  const events = await db
    .prepare(
      `SELECT v.id, v.name, v.date, v.date_precision, f.fetched_at
       FROM event v LEFT JOIN image_fetch f ON f.subject_type = 'event' AND f.subject_id = v.id
       WHERE v.in_window = 1 AND v.date IS NOT NULL AND v.date >= ? AND v.date <= ?`,
    )
    .bind(from, to)
    .all<{ id: number; name: string; date: string; date_precision: string | null; fetched_at: string | null }>();
  const related = new Map<number, string[]>();
  if (events.results.length > 0) {
    const rows = await db
      .prepare(
        `SELECT el.event_id, l.mission_name FROM event_launch el
         JOIN launch l ON l.source_id = el.launch_source_id AND l.id = (SELECT MAX(id) FROM launch WHERE source_id = l.source_id)
         WHERE l.mission_name IS NOT NULL AND el.event_id IN (SELECT id FROM event WHERE in_window = 1 AND date >= ? AND date <= ?) ORDER BY l.id`,
      )
      .bind(from, to)
      .all<{ event_id: number; mission_name: string }>();
    for (const r of rows.results) related.set(r.event_id, [...(related.get(r.event_id) ?? []), r.mission_name]);
  }
  const out: Subject[] = [];
  for (const l of launches.results) {
    if (targetTimeTbd(l.target_time, l.target_time_precision).dateTbd) continue;
    out.push({ type: "launch", id: l.id, anchor: l.target_time, names: missionNames(l.mission_name), fetchedAt: l.fetched_at });
  }
  for (const e of events.results) {
    if (targetTimeTbd(e.date, e.date_precision).dateTbd) continue;
    out.push({ type: "event", id: e.id, anchor: e.date, names: eventNames(e.name, related.get(e.id) ?? []), fetchedAt: e.fetched_at });
  }
  return out.filter((x) => x.names.length > 0 && Number.isFinite(Date.parse(x.anchor)));
}

/** The most searches one subject costs: one per name, but never more than this. */
export const MAX_SEARCHES_PER_SUBJECT = 4;

/**
 * Makes the stored pictures of [subject] exactly [matches]: new ones are added, changed ones are updated, and ones no longer
 * matching (a time that moved, a picture the library dropped, or past the cap) are removed. Replaying the same matches writes
 * nothing, so the read API's stored copies are not rebuilt.
 */
export async function storeMatches(db: D1Database, subject: Pick<Subject, "type" | "id">, matches: Match[], retrievedAt: string, sourceUrl: string, fetchedAt: string): Promise<void> {
  const statements: D1PreparedStatement[] = [];
  for (const m of matches) {
    const i = m.item;
    statements.push(
      db
        .prepare(
          `INSERT INTO nasa_image (nasa_id, title, date, photographer, center, thumbnail_url, image_url, width, height, library_url, retrieved_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT (nasa_id) DO UPDATE SET title = excluded.title, date = excluded.date, photographer = excluded.photographer, center = excluded.center,
             thumbnail_url = excluded.thumbnail_url, image_url = excluded.image_url, width = excluded.width, height = excluded.height,
             library_url = excluded.library_url, retrieved_at = excluded.retrieved_at
           WHERE nasa_image.title IS NOT excluded.title OR nasa_image.date IS NOT excluded.date OR nasa_image.photographer IS NOT excluded.photographer
             OR nasa_image.center IS NOT excluded.center OR nasa_image.thumbnail_url IS NOT excluded.thumbnail_url OR nasa_image.image_url IS NOT excluded.image_url
             OR nasa_image.width IS NOT excluded.width OR nasa_image.height IS NOT excluded.height OR nasa_image.library_url IS NOT excluded.library_url`,
        )
        .bind(i.nasaId, i.title, i.date, m.credit, i.center, m.thumbnail.href, m.image.href, m.image.width, m.image.height, libraryUrl(i.nasaId), retrievedAt),
    );
    statements.push(
      db
        .prepare(
          `INSERT INTO image_match (subject_type, subject_id, image_id, rule_version, keyword, name, name_form, window_start, window_end, anchor, credit, retrieved_at, source_url)
           VALUES (?, ?, (SELECT id FROM nasa_image WHERE nasa_id = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT (subject_type, subject_id, image_id) DO UPDATE SET rule_version = excluded.rule_version, keyword = excluded.keyword, name = excluded.name,
             name_form = excluded.name_form, window_start = excluded.window_start, window_end = excluded.window_end, anchor = excluded.anchor,
             credit = excluded.credit, retrieved_at = excluded.retrieved_at, source_url = excluded.source_url
           WHERE image_match.rule_version IS NOT excluded.rule_version OR image_match.keyword IS NOT excluded.keyword OR image_match.name IS NOT excluded.name
             OR image_match.name_form IS NOT excluded.name_form OR image_match.window_start IS NOT excluded.window_start OR image_match.window_end IS NOT excluded.window_end
             OR image_match.anchor IS NOT excluded.anchor OR image_match.credit IS NOT excluded.credit`,
        )
        .bind(subject.type, subject.id, i.nasaId, RULE_VERSION, m.keyword, m.name, m.nameForm, m.windowStart, m.windowEnd, m.anchor, m.credit, retrievedAt, sourceUrl),
    );
  }
  const ids = matches.map((m) => m.item.nasaId);
  statements.push(
    db
      .prepare(
        `DELETE FROM image_match WHERE subject_type = ? AND subject_id = ?
         AND image_id NOT IN (SELECT id FROM nasa_image WHERE nasa_id IN (${ids.map(() => "?").join(", ") || "NULL"}))`,
      )
      .bind(subject.type, subject.id, ...ids),
    db.prepare("DELETE FROM nasa_image WHERE id NOT IN (SELECT image_id FROM image_match)"),
    db
      .prepare("INSERT INTO image_fetch (subject_type, subject_id, fetched_at) VALUES (?, ?, ?) ON CONFLICT (subject_type, subject_id) DO UPDATE SET fetched_at = excluded.fetched_at")
      .bind(subject.type, subject.id, fetchedAt),
  );
  await db.batch(statements);
}

export interface ImageryReport {
  idle: boolean;
  searches: number;
  subjects: number;
  failed: number;
}

export async function refreshImagery(deps: {
  db: D1Database;
  fetch: typeof fetch;
  now: () => number;
  settings: ImagerySettings;
  log?: (event: string, data: Record<string, unknown>) => void;
}): Promise<ImageryReport> {
  const { db, settings } = deps;
  const log = deps.log ?? ((event, data) => console.log(JSON.stringify({ event, ...data })));
  const now = deps.now();
  const idle: ImageryReport = { idle: true, searches: 0, subjects: 0, failed: 0 };
  // Without a contact URL the library would get a User-Agent that does not name us.
  if (!settings.enabled || settings.userAgent.endsWith("()")) return idle;

  const state = async (key: string) => db.prepare("SELECT value FROM poll_state WHERE key = ?").bind(key).first<string>("value");
  const put = (key: string, value: string) =>
    db.prepare("INSERT INTO poll_state (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value").bind(key, value).run();
  const due = await state(NEXT_DUE);
  if (due !== null && now < Date.parse(due)) return idle;

  const today = new Date(now).toISOString().slice(0, 10);
  const counted = (await state(REQUESTS)) ?? "";
  let used = counted.startsWith(`${today}:`) ? Number(counted.slice(today.length + 1)) || 0 : 0;
  const tomorrow = Date.parse(`${today}T00:00:00Z`) + DAY;

  const all = await subjectsFor(db, now, settings);
  const wanted = all
    .filter((s) => isDue(Date.parse(s.anchor), s.fetchedAt === null ? null : Date.parse(s.fetchedAt), now, settings))
    .sort((a, b) => Math.abs(Date.parse(a.anchor) - now) - Math.abs(Date.parse(b.anchor) - now) || a.id - b.id);

  let searches = 0;
  let subjects = 0;
  let failed = 0;
  let budgetHit = false;
  for (const subject of wanted.slice(0, settings.perTick)) {
    const names = subject.names.slice(0, MAX_SEARCHES_PER_SUBJECT);
    if (used + names.length > settings.dailyRequests) {
      budgetHit = true;
      break;
    }
    const anchor = Date.parse(subject.anchor);
    const from = new Date(anchor - settings.window.beforeDays * DAY).getUTCFullYear();
    const to = new Date(anchor + settings.window.afterDays * DAY).getUTCFullYear();
    const items: NasaItem[] = [];
    let url = "";
    try {
      for (const name of names) {
        used++;
        searches++;
        const result = await search({ fetch: deps.fetch, userAgent: settings.userAgent }, name.text, from, to);
        url = url === "" ? result.url : url;
        items.push(...result.items);
      }
      // The pictures are judged against every name of the subject, whichever search found them, and the newest are kept.
      const kept = matchAll(items, subject.names, anchor, settings.window, settings.maxPerSubject);
      const stamp = new Date(now).toISOString();
      await storeMatches(db, subject, kept, stamp, url, stamp);
      subjects++;
    } catch (err) {
      // What is stored stays; the subject is searched again after the backoff.
      failed++;
      log("nasa-images-failed", { subject: subject.type, error: err instanceof Error ? err.name : "unknown" });
    }
  }
  await put(REQUESTS, `${today}:${used}`);

  // The next look: after a failure with a growing delay, soon when more are waiting, at the next point of any schedule
  // otherwise, and within the hour so that a new Launch is found.
  let next = now + HOUR;
  if (failed > 0) {
    const failures = Number((await state(FAILURES)) ?? "0") + 1;
    await put(FAILURES, String(failures));
    next = now + Math.min(6 * HOUR, 15 * MINUTE * 2 ** (failures - 1));
  } else {
    if (subjects > 0 || (await state(FAILURES)) !== null) await put(FAILURES, "0");
    if (wanted.length > settings.perTick) next = now + MINUTE;
    else {
      for (const s of all) {
        const point = nextPoint(Date.parse(s.anchor), now, settings);
        if (point !== null) next = Math.min(next, Math.max(point, now + MINUTE));
      }
    }
  }
  if (budgetHit || used >= settings.dailyRequests) next = Math.max(next, tomorrow);
  await put(NEXT_DUE, new Date(next).toISOString());
  if (searches > 0) log("nasa-images", { searches, subjects, failed });
  return { idle: false, searches, subjects, failed };
}

export { METHOD, RULE, RULE_VERSION };
