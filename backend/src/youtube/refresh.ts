// Matches third-party YouTube broadcasts to Launches (#9, ADR-0013). Two steps, as the research recommends: discover a channel's new
// videos from its public RSS feed (no key, no quota), then check them with the Data API's videos.list (1 unit a call, up to 50 ids),
// and attach a video to a Launch only by the rule in match.ts. Like the weather job it reads one row (`poll_state.yt_next_due`) and
// stops when nothing is due, and it does nothing at all without the YOUTUBE_API_KEY secret: half-matching from the feed alone is not done.
//
// A failure (no key, a 403, quotaExceeded, a 5xx, a network error) stops the run's checks, leaves everything stored alone and is retried
// later with a growing delay. Calls stop at the day's units budget, while stored data keeps being served.

import {
  attach,
  reinstateAttachment,
  recordDerivation,
  streamsAssertedBy,
  withdrawAttachment,
  type DerivedInput,
} from "../domain";
import { liveLaunchSql } from "../launch-queries";
import { classifyPrecision } from "../ll2/precision";
import { SOURCE_NAME } from "../ll2/shape";
import { videoIdOf } from "../streams";
import { fetchFeed } from "./feed";
import { METHOD, RULE, RULE_VERSION, decide, startOf, type LaunchCandidate, type MatchInputs, type NoMatch } from "./match";
import type { YoutubeSettings } from "./settings";
import { listVideos, MAX_IDS_PER_CALL, YoutubeError, type Video } from "./videos";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
const NEXT_DUE = "yt_next_due";
const FEED_AT = "yt_feed_at";
const FAILURES = "yt_failures";
const UNITS = "yt_units";

export interface YoutubeReport {
  idle: boolean;
  /** Feeds read. */
  feeds: number;
  /** videos.list calls made, which is also the units they cost. */
  calls: number;
  matched: number;
  withdrawn: number;
  /** The kind of failure that stopped the run's checks, if one did. */
  failure: string | null;
  /** Rows whose YouTube-fetched fields were cleared or that were deleted by the retention rule. */
  expired: number;
}

interface VideoRow {
  video_id: string;
  channel_id: string;
  first_seen_at: string;
  state: "candidate" | "matched" | "unmatched";
  fetched_at: string | null;
  title: string | null;
  description: string | null;
  live_state: string | null;
  scheduled_start: string | null;
  actual_start: string | null;
  actual_end: string | null;
  launch_id: number | null;
  stream_id: number | null;
  attachment_id: number | null;
  // What is stored for its Stream, attachment and matched-signal record, read together so a run that changes nothing writes nothing.
  s_title: string | null;
  s_start: string | null;
  s_end: string | null;
  s_live: number | null;
  a_withdrawn: number | null;
  m_inputs: string | null;
}

const watchUrl = (videoId: string) => `https://www.youtube.com/watch?v=${videoId}`;

/** The Launches a video could be the broadcast of: live tries with an hour-or-better Target time, from a day and a half back to the discovery lead and a window ahead. */
async function candidateLaunches(db: D1Database, now: number, s: YoutubeSettings): Promise<LaunchCandidate[]> {
  const from = new Date(now - 36 * HOUR).toISOString();
  const to = new Date(now + (s.leadHours + s.windowBeforeHours) * HOUR).toISOString();
  const { results } = await db
    .prepare(
      `SELECT l.id, l.entity_id, l.mission_name, l.target_time, l.target_time_precision
       FROM launch l JOIN prov_entity e ON e.id = l.entity_id AND e.class != 'Unverified'
       WHERE ${liveLaunchSql("l")}
         AND l.target_time IS NOT NULL AND l.target_time >= ? AND l.target_time <= ?
       ORDER BY l.target_time, l.id`,
    )
    .bind(from, to)
    .all<{ id: number; entity_id: number; mission_name: string | null; target_time: string; target_time_precision: string | null }>();
  return results
    .filter((r) => classifyPrecision(r.target_time_precision) === "hour-or-better")
    .map((r) => ({ id: r.id, entityId: r.entity_id, missionName: r.mission_name, targetTime: r.target_time }));
}

const CLEAR_FETCHED = "title = NULL, description = NULL, live_state = NULL, scheduled_start = NULL, actual_start = NULL, actual_end = NULL, fetched_at = NULL";

export async function refreshYoutube(deps: {
  db: D1Database;
  fetch: typeof fetch;
  now: () => number;
  settings: YoutubeSettings;
  log?: (event: string, data: Record<string, unknown>) => void;
}): Promise<YoutubeReport> {
  const { db, settings: s } = deps;
  const log = deps.log ?? ((event, data) => console.log(JSON.stringify({ event, ...data })));
  const now = deps.now();
  const stamp = new Date(now).toISOString();
  const report: YoutubeReport = { idle: true, feeds: 0, calls: 0, matched: 0, withdrawn: 0, failure: null, expired: 0 };
  // Without the key nothing is matched, and nothing is called; a Preview has no secrets, so it never reaches YouTube.
  if (!s.enabled || s.apiKey === null || s.channels.length === 0 || s.userAgent.endsWith("()")) return report;

  const state = (key: string) => db.prepare("SELECT value FROM poll_state WHERE key = ?").bind(key).first<string>("value");
  const put = (key: string, value: string) =>
    db.prepare("INSERT INTO poll_state (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value").bind(key, value).run();
  const due = await state(NEXT_DUE);
  if (due !== null && now < Date.parse(due)) return report;
  report.idle = false;

  const launches = await candidateLaunches(db, now, s);
  // Feeds are read while a Launch with a known hour is within the lead (or has only just lifted off).
  const discoverable = launches.some((l) => {
    const t = Date.parse(l.targetTime);
    return t >= now - 3 * HOUR && t <= now + s.leadHours * HOUR;
  });

  // 1. Discover.
  const lastFeed = await state(FEED_AT);
  if (discoverable && (lastFeed === null || now - Date.parse(lastFeed) >= s.feedIntervalMinutes * MINUTE)) {
    for (const channel of s.channels) {
      try {
        const entries = await fetchFeed({ fetch: deps.fetch, userAgent: s.userAgent }, channel.id);
        report.feeds++;
        if (entries.length > 0) await db.batch(
          entries.map((e) =>
            db
              .prepare(
                `INSERT INTO yt_video (video_id, channel_id, first_seen_at, feed_updated) VALUES (?, ?, ?, ?)
                 ON CONFLICT (video_id) DO UPDATE SET feed_updated = excluded.feed_updated, needs_check = 1 WHERE yt_video.feed_updated != excluded.feed_updated`,
              )
              .bind(e.videoId, e.channelId, stamp, e.updated),
          ),
        );
      } catch (err) {
        // A feed that cannot be read is not a failure of the checks: the other channel and the checks go on.
        log("youtube-feed-failed", { channel: channel.id, error: err instanceof Error ? err.name : "unknown" });
      }
    }
    await put(FEED_AT, stamp);
  }

  // 2. Check: new or changed entries, and matched videos whose Launch is within `liveLeadHours` of liftoff, until the stream ends.
  const pending = await db.prepare("SELECT video_id FROM yt_video WHERE needs_check = 1 ORDER BY first_seen_at DESC LIMIT 150").all<{ video_id: string }>();
  const live = await db
    .prepare(
      `SELECT v.video_id FROM yt_video v JOIN launch l ON l.id = v.launch_id
       WHERE v.state = 'matched' AND v.actual_end IS NULL AND (v.checked_at IS NULL OR v.checked_at <= ?)
         AND l.target_time >= ? AND l.target_time <= ?`,
    )
    .bind(new Date(now - s.checkIntervalMinutes * MINUTE).toISOString(), new Date(now - 6 * HOUR).toISOString(), new Date(now + s.liveLeadHours * HOUR).toISOString())
    .all<{ video_id: string }>();
  const ids = [...new Set([...pending.results.map((r) => r.video_id), ...live.results.map((r) => r.video_id)])];

  const today = stamp.slice(0, 10);
  const counted = (await state(UNITS)) ?? "";
  let used = counted.startsWith(`${today}:`) ? Number(counted.slice(today.length + 1)) || 0 : 0;
  let budgetHit = false;
  for (let i = 0; i < ids.length && report.failure === null; i += MAX_IDS_PER_CALL) {
    if (used >= s.dailyUnits) {
      budgetHit = true;
      break;
    }
    const chunk = ids.slice(i, i + MAX_IDS_PER_CALL);
    used++;
    report.calls++;
    let videos: Video[];
    try {
      videos = await listVideos({ fetch: deps.fetch, userAgent: s.userAgent, key: s.apiKey }, chunk);
    } catch (err) {
      report.failure = err instanceof YoutubeError ? err.kind : "unknown";
      break;
    }
    const byId = new Map(videos.map((v) => [v.id, v]));
    await db.batch(
      chunk.map((id) => {
        const v = byId.get(id);
        // A video that is gone or private has nothing to match. A channel that is not on the allowlist is never matched.
        if (!v) return db.prepare(`UPDATE yt_video SET needs_check = 0, checked_at = ?, state = 'unmatched', reason = 'unavailable', ${CLEAR_FETCHED} WHERE video_id = ?`).bind(stamp, id);
        return db
          .prepare(
            `UPDATE yt_video SET needs_check = 0, checked_at = ?, fetched_at = ?, title = ?, description = ?, live_state = ?, scheduled_start = ?, actual_start = ?, actual_end = ?,
               channel_id = ? WHERE video_id = ?`,
          )
          .bind(stamp, stamp, v.title, v.description, v.liveState, v.scheduledStart, v.actualStart, v.actualEnd, v.channelId, id);
      }),
    );
  }
  await put(UNITS, `${today}:${used}`);
  if (report.calls > 0) log("youtube", { calls: report.calls, units: used, failed: report.failure !== null });

  // 3. Match what has been fetched, against the Launches it could be about.
  if (report.failure === null) {
    const rows = await db
      .prepare(
        `SELECT v.*, t.title AS s_title, t.start_time AS s_start, t.end_time AS s_end, t.live AS s_live, a.withdrawn_activity_id AS a_withdrawn, m.inputs AS m_inputs
         FROM yt_video v LEFT JOIN stream t ON t.id = v.stream_id LEFT JOIN attachment a ON a.id = v.attachment_id LEFT JOIN yt_match m ON m.attachment_id = v.attachment_id
         WHERE v.state IN ('candidate', 'matched') AND v.fetched_at IS NOT NULL ORDER BY v.first_seen_at, v.video_id`,
      )
      .all<VideoRow>();
    const listed = new Map<number, Set<string>>();
    const llListsIt = async (launchId: number, videoId: string) => {
      if (!listed.has(launchId)) {
        const held = await streamsAssertedBy(db, launchId, SOURCE_NAME);
        listed.set(launchId, new Set([...held].filter(([, a]) => !a.withdrawn).flatMap(([url]) => videoIdOf(url) ?? [])));
      }
      return listed.get(launchId)!.has(videoId);
    };
    for (const row of rows.results) {
      const verdict = decide(
        { videoId: row.video_id, channelId: row.channel_id, title: row.title, description: row.description, scheduledStart: row.scheduled_start, actualStart: row.actual_start },
        s.channels,
        launches,
        s,
      );
      let reason: NoMatch | "ambiguous" | "listed-by-ll2" | null = null;
      if (verdict.kind === "match") {
        // A video LL2 asserts for the Launch, in any URL form, is never added again as Derived.
        if (await llListsIt(verdict.launch.id, row.video_id)) reason = "listed-by-ll2";
        else {
          if (await storeMatch(db, row, verdict.launch, verdict.inputs, stamp)) report.matched++;
          continue;
        }
      } else reason = verdict.kind === "ambiguous" ? "ambiguous" : verdict.reason;
      if (await unmatch(db, row, reason, stamp)) report.withdrawn++;
    }
  }

  // 4. Retention: what was fetched from YouTube is cleared at most `retentionDays` after it was fetched, and a candidate that did not match is deleted.
  report.expired = await expire(db, now, s);

  // The next look.
  let next = now + (discoverable ? s.feedIntervalMinutes : 60) * MINUTE;
  if (report.failure !== null) {
    const failures = Number((await state(FAILURES)) ?? "0") + 1;
    await put(FAILURES, String(failures));
    next = now + Math.min(6 * HOUR, 15 * MINUTE * 2 ** (failures - 1));
    log("youtube-failed", { failure: report.failure });
  } else {
    if ((await state(FAILURES)) !== null) await put(FAILURES, "0");
    const stillLive = await db
      .prepare("SELECT 1 AS x FROM yt_video v JOIN launch l ON l.id = v.launch_id WHERE v.state = 'matched' AND v.actual_end IS NULL AND l.target_time >= ? AND l.target_time <= ? LIMIT 1")
      .bind(new Date(now - 6 * HOUR).toISOString(), new Date(now + s.liveLeadHours * HOUR).toISOString())
      .first();
    if (stillLive) next = Math.min(next, now + s.checkIntervalMinutes * MINUTE);
    if (ids.length > MAX_IDS_PER_CALL * Math.max(1, report.calls)) next = Math.min(next, now + MINUTE);
  }
  if (budgetHit) next = Math.max(next, Date.parse(`${today}T00:00:00Z`) + DAY);
  await put(NEXT_DUE, new Date(next).toISOString());
  return report;
}

/** Attaches the video to the Launch as a Derived Stream, once; later runs only keep its fields and inputs current. True when something was attached or reinstated. */
async function storeMatch(db: D1Database, row: VideoRow, launch: LaunchCandidate, inputs: MatchInputs, stamp: string): Promise<boolean> {
  const live = row.live_state === "live" ? 1 : 0;
  const fields = { title: row.title, startTime: startOf({ scheduledStart: row.scheduled_start, actualStart: row.actual_start }), endTime: row.actual_end };
  const prov: DerivedInput = { class: "Derived", rule: RULE, ruleVersion: RULE_VERSION, derivedFrom: [launch.entityId], method: METHOD, retrievedAt: stamp, sourceUrl: watchUrl(row.video_id) };
  let created = false;
  let { stream_id: streamId, attachment_id: attachmentId } = row;
  if (streamId === null) {
    // The publisher is the channel, as we name it; the URL is the one form we use.
    const stream = await recordDerivation(
      db,
      { type: "stream", url: watchUrl(row.video_id), title: fields.title, publisher: inputs.channelName, typeId: null, typeName: null, priority: null, language: null, live, startTime: fields.startTime, endTime: fields.endTime },
      prov,
    );
    streamId = stream.id;
    created = true;
  } else if (row.s_title !== fields.title || row.s_start !== fields.startTime || row.s_end !== fields.endTime || row.s_live !== live) {
    await db.prepare("UPDATE stream SET title = ?, start_time = ?, end_time = ?, live = ? WHERE id = ?").bind(fields.title, fields.startTime, fields.endTime, live, streamId).run();
  }
  if (attachmentId === null || row.launch_id !== launch.id) {
    // Never attached, or the Launch it fits is another one now: the old attachment is withdrawn and a new one made.
    if (attachmentId !== null && row.a_withdrawn === null) await withdrawAttachment(db, attachmentId, prov);
    attachmentId = (await attach(db, { type: "launch", id: launch.id }, { type: "stream", id: streamId }, prov)).id;
    created = true;
  } else if (row.a_withdrawn !== null) {
    await reinstateAttachment(db, attachmentId);
    created = true;
  }
  const json = JSON.stringify(inputs);
  if (row.m_inputs !== json || attachmentId !== row.attachment_id) {
    await db
      .prepare("INSERT INTO yt_match (attachment_id, video_id, inputs) VALUES (?, ?, ?) ON CONFLICT (attachment_id) DO UPDATE SET inputs = excluded.inputs")
      .bind(attachmentId, row.video_id, json)
      .run();
  }
  if (row.state !== "matched" || row.launch_id !== launch.id || row.stream_id !== streamId || row.attachment_id !== attachmentId) {
    await db.prepare("UPDATE yt_video SET state = 'matched', reason = NULL, launch_id = ?, stream_id = ?, attachment_id = ? WHERE video_id = ?").bind(launch.id, streamId, attachmentId, row.video_id).run();
  }
  return created;
}

/** The video fits no Launch (or two, or LL2 lists it): any attachment is withdrawn, and only the id, the channel and the reason are kept. True when one was withdrawn. */
async function unmatch(db: D1Database, row: VideoRow, reason: string, stamp: string): Promise<boolean> {
  let withdrew = false;
  if (row.attachment_id !== null) {
    if (row.a_withdrawn === null) {
      const prov: DerivedInput = { class: "Derived", rule: RULE, ruleVersion: RULE_VERSION, derivedFrom: [await entityOfLaunch(db, row.launch_id)], method: METHOD, retrievedAt: stamp, sourceUrl: watchUrl(row.video_id) };
      await withdrawAttachment(db, row.attachment_id, prov);
      withdrew = true;
    }
  }
  if (row.stream_id !== null) await db.prepare("UPDATE stream SET title = NULL, start_time = NULL, end_time = NULL, live = NULL WHERE id = ?").bind(row.stream_id).run();
  await db.prepare(`UPDATE yt_video SET state = 'unmatched', reason = ?, ${CLEAR_FETCHED} WHERE video_id = ?`).bind(reason, row.video_id).run();
  return withdrew;
}

async function entityOfLaunch(db: D1Database, launchId: number | null): Promise<number> {
  const id = launchId === null ? null : await db.prepare("SELECT entity_id FROM launch WHERE id = ?").bind(launchId).first<number>("entity_id");
  if (id === null) throw new Error("A matched video has no Launch");
  return id;
}

/** The retention rule. Returns the number of rows cleared or deleted. */
export async function expire(db: D1Database, now: number, s: Pick<YoutubeSettings, "retentionDays">): Promise<number> {
  const cutoff = new Date(now - s.retentionDays * DAY).toISOString();
  // Matched: the fields fetched from YouTube are cleared, on the row and on the Stream, 30 days after they were fetched. The id, the URL,
  // the channel and the matched-signal record stay.
  const stale = await db.prepare("SELECT video_id, stream_id FROM yt_video WHERE fetched_at IS NOT NULL AND fetched_at < ?").bind(cutoff).all<{ video_id: string; stream_id: number | null }>();
  const statements: D1PreparedStatement[] = [];
  for (const r of stale.results) {
    statements.push(db.prepare(`UPDATE yt_video SET ${CLEAR_FETCHED} WHERE video_id = ?`).bind(r.video_id));
    if (r.stream_id !== null) statements.push(db.prepare("UPDATE stream SET title = NULL, start_time = NULL, end_time = NULL, live = NULL WHERE id = ?").bind(r.stream_id));
  }
  // An unmatched candidate, or one never checked, is deleted once it is that old. A video with a Stream keeps its row (ids and reason only).
  const gone = await db.prepare("SELECT COUNT(*) AS n FROM yt_video WHERE first_seen_at < ? AND state != 'matched' AND attachment_id IS NULL").bind(cutoff).first<number>("n");
  statements.push(db.prepare("DELETE FROM yt_video WHERE first_seen_at < ? AND state != 'matched' AND attachment_id IS NULL").bind(cutoff));
  if (statements.length > 0) await db.batch(statements);
  return stale.results.length + (gone ?? 0);
}
