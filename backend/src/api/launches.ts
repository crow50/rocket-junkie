// The read API's view of Launches (#5). Terms follow CONTEXT.md. Reads go straight to D1 in a
// fixed number of queries, whatever the number of Launches: D1 caps queries per Worker
// invocation (50 on the free plan), so nothing here queries once per Launch.

import { targetTimeTbd } from "../ll2/precision";
import { getPollState } from "../ll2/state";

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
  pad_name: string | null;
  pad_latitude: number | null;
  pad_longitude: number | null;
}

// The live Launch for a source identifier is the latest one sharing it (ADR-0004).
const LIVE = "l.id = (SELECT MAX(id) FROM launch WHERE source_id = l.source_id)";

/** Which Launches a read covers: SQL usable as `launch.id IN (...)`, with its bound values. */
interface Scope {
  sql: string;
  binds: number[];
}
/** The Launches `GET /launches` lists: live and still upcoming as far as the poller knows. */
const UPCOMING: Scope = {
  sql: `SELECT l.id FROM launch l JOIN launch_poll_state s ON s.launch_id = l.id WHERE s.upcoming = 1 AND ${LIVE}`,
  binds: [],
};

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
  url: string;
  title: string | null;
}

type Attached = Map<number, ReturnType<typeof attachedJson>[]>;

/**
 * Streams or References attached to the Launches in `scope`, grouped by Launch,
 * each with the Provenance of its attachment: how it came to be attached. Hidden when either the
 * attachment or the item itself is Unverified.
 */
async function attached(db: D1Database, type: "stream" | "reference", scope: Scope): Promise<Attached> {
  const { results } = await db
    .prepare(
      `SELECT a.subject_id AS launch_id, i.url, i.title, ${PROVENANCE_COLUMNS("e")}
       FROM attachment a
       JOIN prov_entity e ON e.id = a.entity_id ${PROVENANCE_JOINS("e")}
       JOIN ${type} i ON i.id = a.item_id
       JOIN prov_entity ie ON ie.id = i.entity_id
       WHERE a.subject_type = 'launch' AND a.item_type = '${type}' AND a.subject_id IN (${scope.sql})
         AND e.class != 'Unverified' AND ie.class != 'Unverified'
       ORDER BY a.id`,
    )
    .bind(...scope.binds)
    .all<AttachedRow>();
  const out: Attached = new Map();
  for (const r of results) out.set(r.launch_id, [...(out.get(r.launch_id) ?? []), attachedJson(r)]);
  return out;
}

function attachedJson(r: AttachedRow) {
  return { url: r.url, title: r.title, provenance: provenance(r) };
}

function toJson(r: LaunchRow, streams: Attached, references: Attached) {
  return {
    id: String(r.id),
    name: r.name,
    status: r.status,
    statusAbbrev: r.status_abbrev,
    targetTime: r.target_time,
    targetTimePrecision: r.target_time_precision,
    ...targetTimeTbd(r.target_time, r.target_time_precision),
    windowStart: r.window_start,
    windowEnd: r.window_end,
    rocket: r.rocket_name,
    agency: r.agency_name,
    mission: r.mission_name,
    missionDescription: r.mission_description,
    pad: r.pad_name === null ? null : { name: r.pad_name, latitude: r.pad_latitude, longitude: r.pad_longitude },
    streams: streams.get(r.id) ?? [],
    references: references.get(r.id) ?? [],
    provenance: provenance(r),
  };
}

/**
 * When the stored data was last known current: the start of the last successful poll, incremental
 * or sweep, whichever is later. Null before any poll has succeeded. A failed poll leaves it alone.
 */
async function dataAsOf(db: D1Database): Promise<string | null> {
  const { lastIncrementalAt, lastSweepAt } = await getPollState(db);
  const times = [lastIncrementalAt, lastSweepAt].filter((t): t is string => t !== null);
  return times.length ? times.reduce((a, b) => (Date.parse(a) >= Date.parse(b) ? a : b)) : null;
}

/**
 * The Launches in `scope`, in Target time order, each with its Streams, References and Provenance.
 * Unverified Launches are never shown (ADR-0004: default reads exclude Unverified by class alone).
 */
async function launches(db: D1Database, scope: Scope) {
  const { results } = await db
    .prepare(
      `SELECT l.*, p.name AS pad_name, p.latitude AS pad_latitude, p.longitude AS pad_longitude, ${PROVENANCE_COLUMNS("e")}
       FROM launch l
       JOIN prov_entity e ON e.id = l.entity_id ${PROVENANCE_JOINS("e")}
       LEFT JOIN pad p ON p.id = l.pad_id
       WHERE l.id IN (${scope.sql}) AND e.class != 'Unverified'
       ORDER BY l.target_time, l.id`,
    )
    .bind(...scope.binds)
    .all<LaunchRow>();
  const streams = await attached(db, "stream", scope);
  const references = await attached(db, "reference", scope);
  return results.map((r) => toJson(r, streams, references));
}

/** Body of `GET /launches`: the live, upcoming Launches in Target time order. */
export async function listUpcoming(db: D1Database) {
  return { dataAsOf: await dataAsOf(db), launches: await launches(db, UPCOMING) };
}

/** Body of `GET /launches/:id`, or null when there is no such Launch. */
export async function getLaunch(db: D1Database, id: number) {
  const [launch] = await launches(db, { sql: "?", binds: [id] });
  return launch ? { dataAsOf: await dataAsOf(db), launch } : null;
}
