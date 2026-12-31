// Canonical SQL predicates, Provenance column/join fragments, outcome status IDs, and D1 chunking
// helpers shared across domain writes, LL2 state queries, the read API, weather, imagery, and YouTube (#221).

/**
 * LL2 status ids that mean a try has a final outcome (Success, Failure, Partial Failure, Payload Deployed).
 * Single source of truth used by both poller scheduling and the read API's Recent scope.
 */
export const OUTCOME_STATUS_IDS = ["3", "4", "7", "9"] as const;
export const FINAL_STATUS_IDS: ReadonlySet<string> = new Set(OUTCOME_STATUS_IDS);
export const OUTCOME_STATUS_SQL = OUTCOME_STATUS_IDS.map((id) => `'${id}'`).join(", ");

/** Status name for a Scrubbed try (whether asserted by LL2 or inferred as a Derived fact). */
export const SCRUBBED_STATUS = "Scrubbed";

/** SQL predicate identifying the live Launch for its source identifier: the latest row sharing it (ADR-0004). */
export const liveLaunchSql = (alias = "l") =>
  `${alias}.id = (SELECT MAX(id) FROM launch WHERE source_id = ${alias}.source_id)`;

/**
 * SQL predicate for a Launch marked Scrubbed by an inferred fact.
 * Excludes Unverified facts by default (ADR-0004).
 */
export const inferredScrubbedSql = (alias = "l", { includeUnverified = false } = {}) =>
  `EXISTS (SELECT 1 FROM fact f JOIN prov_entity fe ON fe.id = f.entity_id ` +
  `WHERE f.subject_type = 'launch' AND f.subject_id = ${alias}.id AND f.key = 'status' AND f.value = '${SCRUBBED_STATUS}'` +
  (includeUnverified ? ")" : " AND fe.class != 'Unverified')");

/**
 * SQL predicate for a Launch that is NOT Scrubbed (neither by an asserted status nor by a non-Unverified inferred fact).
 */
export const notScrubbedSql = (alias = "l") =>
  `(${alias}.status IS NULL OR ${alias}.status != '${SCRUBBED_STATUS}') AND NOT ${inferredScrubbedSql(alias)}`;

/** Which Launches a read covers: SQL usable as `launch.id IN (...)`, with its bound values. */
export interface LaunchScope {
  sql: string;
  binds: Array<number | string>;
}

/**
 * Launches that flew (the live try with an outcome) or were scrubbed (any try with a non-Unverified
 * inferred Scrubbed fact) whose Target time is at or after `cutoff`, an ISO time (#47, #221).
 */
export const recentLaunchScope = (cutoff: string): LaunchScope => ({
  sql: `SELECT l.id FROM launch l WHERE l.target_time IS NOT NULL AND l.target_time >= ?
    AND ((l.status_source_id IN (${OUTCOME_STATUS_SQL}) AND ${liveLaunchSql("l")})
      OR ${inferredScrubbedSql("l")})`,
  binds: [cutoff],
});

/** Columns returned by `provenanceColumns()`. */
export interface ProvenanceRow {
  p_entity_id: number;
  p_class: "Asserted" | "Derived" | "Unverified";
  p_agent_kind: "source" | "rule";
  p_agent_name: string;
  p_agent_version: string;
  p_method: string;
  p_retrieved_at: string;
  p_source_url: string | null;
}

export const provenanceColumns = (entity = "e") => `
  ${entity}.id AS p_entity_id, ${entity}.class AS p_class,
  ag.kind AS p_agent_kind, ag.name AS p_agent_name, ag.version AS p_agent_version,
  ac.method AS p_method, ac.retrieved_at AS p_retrieved_at, ac.source_url AS p_source_url`;

export const provenanceJoins = (entity = "e") => `
  JOIN prov_activity ac ON ac.id = ${entity}.activity_id
  JOIN prov_agent ag ON ag.id = ac.agent_id`;

export const entityProvenanceJoins = (table: string, entity = "e") => `
  JOIN prov_entity ${entity} ON ${entity}.id = ${table}.entity_id
  ${provenanceJoins(entity)}`;

/** D1 allows 100 bound values per query, so `IN (...)` lists are queried in 90-item slices. */
export const D1_CHUNK_SIZE = 90;

export function d1Chunks<T>(values: readonly T[], size = D1_CHUNK_SIZE): T[][] {
  const out: T[][] = [];
  for (let i = 0; i < values.length; i += size) out.push(values.slice(i, i + size));
  return out;
}

export const inPlaceholders = (count: number): string => Array.from({ length: count }, () => "?").join(", ");
