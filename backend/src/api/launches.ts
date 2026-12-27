// The read API's view of Launches (#5). Terms follow CONTEXT.md. Reads go straight to D1 in a
// fixed number of queries, whatever the number of Launches: D1 caps queries per Worker
// invocation (50 on the free plan), so nothing here queries once per Launch.

import { launchState, overdueAfter } from "../launch-state";
import { imagesFor } from "./images";
import { targetTimeTbd } from "../ll2/precision";
import { playbackKind, rankStreams, type StreamRanking } from "../streams";
import { skyCoverAt } from "../weather/forecast";
import { isPlace, samePlace } from "../weather/place";

interface LaunchRow extends ProvenanceRow {
  id: number;
  name: string;
  target_time: string | null;
  target_time_precision: string | null;
  status: string | null;
  status_abbrev: string | null;
  window_start: string | null;
  window_end: string | null;
  rocket_name: string | null;
  agency_name: string | null;
  mission_name: string | null;
  mission_description: string | null;
  webcast_live: number | null;
  pad_name: string | null;
  pad_latitude: number | null;
  pad_longitude: number | null;
}

/** A stored forecast for a place (#16). */
interface PlaceWeatherRow {
  place: string;
  latitude: number;
  longitude: number;
  source: string;
  source_url: string;
  retrieved_at: string;
  /** A JSON array of [epochSeconds, percent]. */
  series: string;
}

// The live Launch for a source identifier is the latest one sharing it (ADR-0004).
const LIVE = "l.id = (SELECT MAX(id) FROM launch WHERE source_id = l.source_id)";

/** Which Launches a read covers: SQL usable as `launch.id IN (...)`, with its bound values. */
interface Scope {
  sql: string;
  binds: Array<number | string>;
}
/** The Launches `GET /launches` lists: live and still upcoming as far as the poller knows. */
const UPCOMING: Scope = {
  sql: `SELECT l.id FROM launch l JOIN launch_poll_state s ON s.launch_id = l.id WHERE s.upcoming = 1 AND ${LIVE}`,
  binds: [],
};

/**
 * LL2 status ids that mean a try has an outcome (Success, Failure, Partial Failure, Payload Deployed); the same
 * four the poller plans by (FINAL_STATUS_IDS in ll2/schedule.ts).
 */
const OUTCOME_STATUS_IDS = "'3', '4', '7', '9'";

/**
 * Launches that flew (the live try with an outcome) or were scrubbed (any try we inferred Scrubbed) whose Target
 * time is at or after `cutoff`, an ISO time (#47). The list keeps them beside the upcoming ones so the app can show
 * Recent and ask "Did you see it?" without waiting for the poller to learn the Launch has ended. A body is a stored
 * copy, so the poller bumps the read version when one ages out (ll2/recent.ts).
 */
export const recentScope = (cutoff: string): Scope => ({
  sql: `SELECT l.id FROM launch l WHERE l.target_time IS NOT NULL AND l.target_time >= ?
    AND ((l.status_source_id IN (${OUTCOME_STATUS_IDS}) AND ${LIVE})
      OR EXISTS (SELECT 1 FROM fact f WHERE f.subject_type = 'launch' AND f.subject_id = l.id AND f.key = 'status' AND f.value = 'Scrubbed'))`,
  binds: [cutoff],
});

const either = (a: Scope, b: Scope): Scope => ({ sql: `${a.sql} UNION ${b.sql}`, binds: [...a.binds, ...b.binds] });

interface ProvenanceRow {
  p_class: string;
  p_agent_kind: "source" | "rule";
  p_agent_name: string;
  p_agent_version: string;
  p_method: string;
  p_retrieved_at: string;
  p_source_url: string | null;
}
const PROVENANCE_COLUMNS = (entity: string) => `
  ${entity}.class AS p_class, ag.kind AS p_agent_kind, ag.name AS p_agent_name, ag.version AS p_agent_version,
  ac.method AS p_method, ac.retrieved_at AS p_retrieved_at, ac.source_url AS p_source_url`;
const PROVENANCE_JOINS = (entity: string) => `
  JOIN prov_activity ac ON ac.id = ${entity}.activity_id
  JOIN prov_agent ag ON ag.id = ac.agent_id`;

/** The Provenance summary a client shows in "Why am I seeing this?" (ADR-0003). */
function provenance(r: ProvenanceRow) {
  return {
    class: r.p_class,
    agent: { kind: r.p_agent_kind, name: r.p_agent_name, version: r.p_agent_kind === "rule" ? r.p_agent_version : null },
    method: r.p_method,
    retrievedAt: r.p_retrieved_at,
    sourceUrl: r.p_source_url,
  };
}

interface AttachedRow extends ProvenanceRow {
  launch_id: number;
  item_id: number;
  url: string;
  title: string | null;
}
interface ReferenceRow extends AttachedRow {
  kind: string | null;
  about: string | null;
  about_name: string | null;
  /** A JSON array. */
  fields: string;
}

interface StreamRow extends AttachedRow {
  /** A JSON object, for a Stream matched by rule (#9). */
  match_inputs: string | null;
  publisher: string | null;
  type_id: string | null;
  type_name: string | null;
  priority: number | null;
  language: string | null;
  hidden_reason: string | null;
  live: number | null;
  start_time: string | null;
  end_time: string | null;
}

const STREAM_COLUMNS = `i.publisher, i.type_id, i.type_name, i.priority, i.language, i.live, i.start_time, i.end_time,
  i.hidden_reason, ym.inputs AS match_inputs`;

/**
 * A Stream we matched from a third party's YouTube channel (#9): Derived by the rule `stream-match`. Its title, times and live state
 * are YouTube's, so they are held to the API terms (ADR-0013), and its liveness is YouTube's, not LL2's webcast flag.
 */
const isThirdParty = (r: ProvenanceRow) => r.p_class === "Derived" && r.p_agent_name === "stream-match";

function streamJson(r: StreamRow, webcastLive: boolean, current: boolean) {
  return {
    id: String(r.item_id),
    url: r.url,
    title: r.title,
    publisher: r.publisher,
    // LL2's own classification, repeated as given: we never call a Stream official ourselves.
    ll2Type: r.type_name === null ? null : { id: r.type_id, name: r.type_name },
    language: r.language,
    playbackKind: playbackKind(r.url),
    hidden: r.hidden_reason !== null,
    hiddenReason: r.hidden_reason,
    // LL2's per-Stream flag is only refreshed by a detailed lookup, so it counts only while on. A Stream matched from YouTube is
    // live as YouTube says, while its Launch is a current try.
    live: isThirdParty(r) ? current && r.live === 1 : webcastLive && r.live === 1,
    startTime: r.start_time,
    endTime: r.end_time,
    // For a matched Stream, the inputs of the rule that held (the channel, the start and window, the signal and the form of the name).
    provenance: r.match_inputs === null ? provenance(r) : { ...provenance(r), inputs: JSON.parse(r.match_inputs) as unknown },
  };
}

const referenceJson = (r: ReferenceRow) => ({
  id: String(r.item_id),
  url: r.url,
  title: r.title,
  kind: r.kind,
  about: r.about,
  aboutName: r.about_name,
  provenance: { ...provenance(r), fields: (JSON.parse(r.fields) as string[]).sort() },
});

const REFERENCE_COLUMNS = `i.kind, i.about, i.about_name,
  (SELECT json_group_array(field) FROM attachment_field WHERE attachment_id = a.id) AS fields`;

/**
 * Streams or References attached to the Launches in `scope`, grouped by Launch,
 * each with the Provenance of its attachment: how it came to be attached. Hidden when either the
 * attachment or the item itself is Unverified, or the attachment is withdrawn.
 */
async function attached<Row extends AttachedRow, Json>(
  db: D1Database,
  type: "stream" | "reference",
  scope: Scope,
  columns: string[],
  toJson: (r: Row) => Json,
  /** Streams matched from YouTube (#9) are left out unless asked for: the list carries them only when the owner has said it may. */
  thirdParty = true,
): Promise<Map<number, Json[]>> {
  const { results } = await db
    .prepare(
      `SELECT ${["a.subject_id AS launch_id", "a.item_id", "i.url", "i.title", ...columns].join(", ")},
       ${PROVENANCE_COLUMNS("e")}
       FROM attachment a
       JOIN prov_entity e ON e.id = a.entity_id ${PROVENANCE_JOINS("e")}
       JOIN ${type} i ON i.id = a.item_id
       JOIN prov_entity ie ON ie.id = i.entity_id
       ${type === "stream" ? "LEFT JOIN yt_match ym ON ym.attachment_id = a.id" : ""}
       WHERE a.subject_type = 'launch' AND a.item_type = '${type}' AND a.subject_id IN (${scope.sql})
         AND e.class != 'Unverified' AND ie.class != 'Unverified' AND a.withdrawn_activity_id IS NULL
         ${thirdParty ? "" : "AND NOT (e.class = 'Derived' AND ag.name = 'stream-match')"}
       ORDER BY a.id`,
    )
    .bind(...scope.binds)
    .all<Row>();
  const out = new Map<number, Json[]>();
  for (const r of results) out.set(r.launch_id, [...(out.get(r.launch_id) ?? []), toJson(r)]);
  return out;
}

interface ScrubRow extends ProvenanceRow {
  launch_id: number;
  evidence: string | null;
}
type Scrubs = Map<number, { evidence: string | null; provenance: ReturnType<typeof provenance> }>;

/**
 * The scrub of each Scrubbed Launch in `scope` (#6): the inferred fact's evidence and its Derived
 * Provenance, which names the rule and its version.
 */
async function scrubs(db: D1Database, scope: Scope): Promise<Scrubs> {
  const { results } = await db
    .prepare(
      `SELECT f.subject_id AS launch_id, f.evidence, ${PROVENANCE_COLUMNS("e")}
       FROM fact f
       JOIN prov_entity e ON e.id = f.entity_id ${PROVENANCE_JOINS("e")}
       WHERE f.subject_type = 'launch' AND f.key = 'status' AND f.value = 'Scrubbed'
         AND f.subject_id IN (${scope.sql}) AND e.class != 'Unverified'
       ORDER BY f.id`,
    )
    .bind(...scope.binds)
    .all<ScrubRow>();
  const out: Scrubs = new Map();
  for (const r of results) {
    if (!out.has(r.launch_id)) out.set(r.launch_id, { evidence: r.evidence, provenance: provenance(r) });
  }
  return out;
}

interface Links {
  previous: Map<number, number>;
  next: Map<number, number>;
}

/** Each Launch's link to its previous try and from its next try, for the Launches in `scope`. */
async function links(db: D1Database, scope: Scope): Promise<Links> {
  const { results } = await db
    .prepare(
      `SELECT lp.launch_id, lp.previous_launch_id FROM launch_previous lp
       JOIN prov_entity e ON e.id = lp.entity_id
       WHERE e.class != 'Unverified' AND (lp.launch_id IN (${scope.sql}) OR lp.previous_launch_id IN (${scope.sql}))`,
    )
    .bind(...scope.binds, ...scope.binds)
    .all<{ launch_id: number; previous_launch_id: number }>();
  const out: Links = { previous: new Map(), next: new Map() };
  for (const r of results) {
    out.previous.set(r.launch_id, r.previous_launch_id);
    out.next.set(r.previous_launch_id, r.launch_id);
  }
  return out;
}

const idOrNull = (id: number | undefined) => (id === undefined ? null : String(id));

interface RocketDetailRow extends ProvenanceRow {
  launch_id: number;
  vehicle: string | null;
  boosters: string | null;
  spacecraft: string | null;
}

/**
 * A Launch's rocket (#60, ADR-0008): the configuration and the boosters with their landings, as LL2
 * gave them in its last detailed response, and the retrieval they came from. Always Asserted.
 */
async function rocketDetails(db: D1Database, scope: Scope) {
  const { results } = await db
    .prepare(
      `SELECT d.launch_id, d.vehicle, d.boosters, d.spacecraft, 'Asserted' AS p_class, ag.kind AS p_agent_kind, ag.name AS p_agent_name,
         ag.version AS p_agent_version, ac.method AS p_method, ac.retrieved_at AS p_retrieved_at, ac.source_url AS p_source_url
       FROM launch_rocket_detail d
       JOIN prov_activity ac ON ac.id = d.activity_id JOIN prov_agent ag ON ag.id = ac.agent_id
       WHERE d.launch_id IN (${scope.sql})`,
    )
    .bind(...scope.binds)
    .all<RocketDetailRow>();
  return new Map(
    results.map((r) => [
      r.launch_id,
      {
        vehicle: r.vehicle === null ? null : (JSON.parse(r.vehicle) as unknown),
        boosters: r.boosters === null ? null : (JSON.parse(r.boosters) as unknown),
        spacecraft: r.spacecraft === null ? null : (JSON.parse(r.spacecraft) as unknown),
        provenance: provenance(r),
      },
    ]),
  );
}

/**
 * The forecast sky cover at a place for a Launch's Target time (#16): the forecast hour nearest the time, from the place's stored
 * forecast. Null for a Launch without a precise time, or one the forecast does not reach. Always Asserted by the weather
 * service, which the object names. Used for the pad and for each booster's landing site, which may be the same place.
 */
function weatherJson(forecast: PlaceWeatherRow | undefined, targetTime: string | null, precision: string | null) {
  if (forecast === undefined || targetTime === null) return null;
  const { dateTbd, timeTbd } = targetTimeTbd(targetTime, precision);
  if (dateTbd || timeTbd) return null;
  const sky = skyCoverAt(JSON.parse(forecast.series) as Array<[number, number]>, Date.parse(targetTime));
  if (sky === null) return null;
  return {
    skyCoverPercent: sky.percent,
    forecastFor: new Date(sky.at).toISOString(),
    source: forecast.source,
    // MET Norway's terms require credit (CC BY 4.0).
    credit: forecast.source === "MET Norway" ? "Weather data from MET Norway, CC BY 4.0" : null,
    provenance: {
      class: "Asserted",
      agent: { kind: "source", name: forecast.source, version: null },
      method: "forecast",
      retrievedAt: forecast.retrieved_at,
      sourceUrl: forecast.source_url,
    },
  };
}

/** The stored forecast for the place a pair of coordinates is in (within a kilometre of it), if there is one. */
const forecastAt = (forecasts: PlaceWeatherRow[], latitude: unknown, longitude: unknown) =>
  typeof latitude === "number" && typeof longitude === "number" && isPlace(latitude, longitude) ? samePlace(forecasts, latitude, longitude) : undefined;

/**
 * A Launch's rocket as stored, with each booster's landing given a `weather`: the sky cover forecast at its landing site for the
 * Launch's Target time (the landing follows liftoff by minutes), or null when the site has no coordinates (a drone ship moves) or
 * no forecast. A landing at the same place as the pad has the same forecast, from the same stored row.
 */
function withLandingWeather(detail: { vehicle: unknown; boosters: unknown; spacecraft: unknown; provenance: unknown } | undefined, r: LaunchRow, forecasts: PlaceWeatherRow[]) {
  if (detail === undefined) return null;
  const withWeather = (b: unknown) => {
    const landing = (b as { landing?: Record<string, unknown> | null } | null)?.landing;
    if (!landing || typeof landing !== "object") return b;
    const weather = weatherJson(forecastAt(forecasts, landing.latitude, landing.longitude), r.target_time, r.target_time_precision);
    return { ...(b as object), landing: { ...landing, weather } };
  };
  // The spacecraft's landing (#177) is read the same way: a ship returning to the pad is at the pad's place, so it has that forecast.
  return {
    ...detail,
    boosters: Array.isArray(detail.boosters) ? detail.boosters.map(withWeather) : detail.boosters,
    spacecraft: Array.isArray(detail.spacecraft) ? detail.spacecraft.map(withWeather) : detail.spacecraft,
  };
}

interface TimelineRow extends ProvenanceRow {
  steps: string;
}

/**
 * A Launch's planned timeline (#107): the steps LL2 listed in its last detailed response that showed one, with the retrieval they came
 * from. Null until a detailed lookup has shown a timeline; `steps` is empty when LL2 lists none. Always Asserted. On the Launch's own page
 * only: the list is already large.
 */
async function timelineFor(db: D1Database, launchId: number) {
  const row = await db
    .prepare(
      `SELECT t.steps, 'Asserted' AS p_class, ag.kind AS p_agent_kind, ag.name AS p_agent_name,
         ag.version AS p_agent_version, ac.method AS p_method, ac.retrieved_at AS p_retrieved_at, ac.source_url AS p_source_url
       FROM launch_timeline t
       JOIN prov_activity ac ON ac.id = t.activity_id JOIN prov_agent ag ON ag.id = ac.agent_id
       WHERE t.launch_id = ?`,
    )
    .bind(launchId)
    .first<TimelineRow>();
  return row ? { steps: JSON.parse(row.steps) as unknown, provenance: provenance(row) } : null;
}

interface Related {
  rocketDetail: Awaited<ReturnType<typeof rocketDetails>>;
  streams: Map<number, StreamRow[]>;
  references: Map<number, ReturnType<typeof referenceJson>[]>;
  scrubs: Scrubs;
  links: Links;
  /** Every stored forecast: the table is as small as the places upcoming Launches use. */
  forecasts: PlaceWeatherRow[];
}

/** A Launch's Streams as listed: in ranked order. Priority only decides the order. */
function ranked(rows: StreamRow[], ranking: StreamRanking, webcastLive: boolean, current: boolean) {
  const rankable = rows.map((row) => {
    const json = streamJson(row, webcastLive, current);
    // A Stream matched from YouTube ranks as an Unofficial Webcast, but its `ll2Type` stays null: that is LL2's claim, not ours.
    const typeName = isThirdParty(row) ? "Unofficial Webcast" : row.type_name;
    return { json, typeName, publisher: row.publisher, priority: row.priority, live: json.live, startTime: row.start_time };
  });
  return rankStreams(rankable, ranking).map((s) => s.json);
}

function toJson(r: LaunchRow, { rocketDetail, streams, references, scrubs, links, forecasts }: Related, ranking: StreamRanking) {
  // One mapping for every client (#47); a scrub we inferred wins over what LL2 says.
  const state = launchState(r.status, scrubs.has(r.id));
  return {
    id: String(r.id),
    name: r.name,
    status: r.status,
    statusAbbrev: r.status_abbrev,
    state,
    // When the Launch becomes overdue; the phone compares it with the server's time (the body is a stored copy).
    overdueAfter: overdueAfter(state, r.target_time, r.target_time_precision, r.window_end),
    targetTime: r.target_time,
    targetTimePrecision: r.target_time_precision,
    ...targetTimeTbd(r.target_time, r.target_time_precision),
    windowStart: r.window_start,
    windowEnd: r.window_end,
    rocket: r.rocket_name,
    // From a detailed lookup, so null until the Launch has had one (#60).
    rocketDetail: withLandingWeather(rocketDetail.get(r.id), r, forecasts),
    agency: r.agency_name,
    mission: r.mission_name,
    missionDescription: r.mission_description,
    pad: r.pad_name === null ? null : { name: r.pad_name, latitude: r.pad_latitude, longitude: r.pad_longitude },
    // The pad's forecast sky cover at the Target time, from the Worker's own fetch (#16); null when there is none.
    weather: weatherJson(forecastAt(forecasts, r.pad_latitude, r.pad_longitude), r.target_time, r.target_time_precision),
    // A Scrubbed try is frozen with the flag it had; its webcast is over.
    streams: ranked(streams.get(r.id) ?? [], ranking, r.webcast_live === 1 && !scrubs.has(r.id), !scrubs.has(r.id)),
    references: references.get(r.id) ?? [],
    scrub: scrubs.get(r.id) ?? null,
    previousLaunchId: idOrNull(links.previous.get(r.id)),
    nextLaunchId: idOrNull(links.next.get(r.id)),
    provenance: provenance(r),
  };
}

/**
 * The Launches in `scope`, in Target time order, each with its Streams, References and Provenance.
 * Unverified Launches are never shown (ADR-0004: default reads exclude Unverified by class alone).
 */
async function launches(db: D1Database, scope: Scope, ranking: StreamRanking, thirdPartyStreams: boolean) {
  const { results } = await db
    .prepare(
      `SELECT l.*, p.name AS pad_name, p.latitude AS pad_latitude, p.longitude AS pad_longitude,
         ${PROVENANCE_COLUMNS("e")}
       FROM launch l
       JOIN prov_entity e ON e.id = l.entity_id ${PROVENANCE_JOINS("e")}
       LEFT JOIN pad p ON p.id = l.pad_id
       WHERE l.id IN (${scope.sql}) AND e.class != 'Unverified'
       ORDER BY l.target_time, l.id`,
    )
    .bind(...scope.binds)
    .all<LaunchRow>();
  const related: Related = {
    rocketDetail: await rocketDetails(db, scope),
    streams: await attached(db, "stream", scope, [STREAM_COLUMNS], (row: StreamRow) => row, thirdPartyStreams),
    references: await attached(db, "reference", scope, [REFERENCE_COLUMNS], referenceJson),
    scrubs: await scrubs(db, scope),
    links: await links(db, scope),
    forecasts: (await db.prepare("SELECT place, latitude, longitude, source, source_url, retrieved_at, series FROM place_weather").all<PlaceWeatherRow>()).results,
  };
  return results.map((r) => toJson(r, related, ranking));
}

/**
 * The `launches` of `GET /launches`: the live, upcoming Launches, and the recent ones (#47) when [recentCutoff] is
 * given, in Target time order.
 */
export const upcomingLaunches = (db: D1Database, ranking: StreamRanking, recentCutoff?: string, thirdPartyStreams = false) =>
  launches(db, recentCutoff === undefined ? UPCOMING : either(UPCOMING, recentScope(recentCutoff)), ranking, thirdPartyStreams);

/** The `launch` of `GET /launches/:id`, with its `images`, or null when there is no such Launch. */
export async function launchById(db: D1Database, id: number, ranking: StreamRanking) {
  // A Launch's own page carries the Streams matched from YouTube (the list does not unless the owner has allowed it, #9) and the pictures
  // from NASA's library (#31, never in the list).
  const [launch] = await launches(db, { sql: "?", binds: [id] }, ranking, true);
  return launch ? { ...launch, timeline: await timelineFor(db, id), images: await imagesFor(db, "launch", id) } : null;
}
