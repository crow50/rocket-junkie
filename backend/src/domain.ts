// Domain module for the Provenance-aware data model (ADR-0003, ADR-0004).
// The only writer of the provenance and item tables: it checks what SQLite cannot enforce
// (attachment subjects, derivation sources, the frozen-Launch rule). Terms follow CONTEXT.md.
// Writes are sequential statements, not one transaction: the single poller is the only writer.

import { hiddenReason } from "./streams";

export type ProvenanceClass = "Asserted" | "Derived" | "Unverified";
export type SubjectType = "launch"; // Events join later without reshaping Streams
export type Subject = { type: SubjectType; id: number };

interface ActivityInput {
  method: string;
  retrievedAt: string;
  sourceUrl?: string;
}
export interface AssertedInput extends ActivityInput {
  class: "Asserted";
  source: string;
}
export interface UnverifiedInput extends ActivityInput {
  class: "Unverified";
  source: string;
}
export interface DerivedInput extends ActivityInput {
  class: "Derived";
  rule: string;
  ruleVersion: string;
  /** Entity ids (from `entityId` on stored items) of the records this was derived from. */
  derivedFrom: number[];
}
export type ProvenanceInput = AssertedInput | DerivedInput | UnverifiedInput;

export interface Provenance {
  class: ProvenanceClass;
  agent: { kind: "source" | "rule"; name: string; version: string };
  retrievedAt: string;
  method: string;
  sourceUrl: string | null;
  derivedFrom: number[];
}

export interface Launch {
  id: number;
  name: string;
  targetTime: string | null;
  /** As stated by the source; never collapsed to a smaller set. */
  targetTimePrecision: string | null;
  /** As stated by the source; unseen values pass through. */
  status: string | null;
  padId: number | null;
  /** The source's own identifier; not unique per Launch. */
  sourceId: string | null;
  /** The source's id and abbreviation for `status`, as given. */
  statusSourceId: string | null;
  statusAbbrev: string | null;
  windowStart: string | null;
  windowEnd: string | null;
  rocketName: string | null;
  agencyName: string | null;
  /** The source's identifier for the agency (per-agency push topics need it). */
  agencySourceId: string | null;
  missionName: string | null;
  missionDescription: string | null;
  /** 1 while the source says the webcast is on, 0 while it says not; null if never stated. */
  webcastLive: number | null;
}

/**
 * Launch fields that hold only their latest value (no history), mapped to their columns.
 * Target time, its precision and status are handled separately because they keep history.
 */
const LAUNCH_DETAIL_COLUMNS = {
  name: "name",
  padId: "pad_id",
  sourceId: "source_id",
  statusSourceId: "status_source_id",
  statusAbbrev: "status_abbrev",
  windowStart: "window_start",
  windowEnd: "window_end",
  rocketName: "rocket_name",
  agencyName: "agency_name",
  agencySourceId: "agency_source_id",
  missionName: "mission_name",
  missionDescription: "mission_description",
  webcastLive: "webcast_live",
} as const;
type LaunchDetailKey = keyof typeof LAUNCH_DETAIL_COLUMNS;
const LAUNCH_COLUMNS: Record<keyof Launch, string> = {
  id: "id",
  targetTime: "target_time",
  targetTimePrecision: "target_time_precision",
  status: "status",
  ...LAUNCH_DETAIL_COLUMNS,
};
export interface Pad {
  id: number;
  name: string;
  latitude: number | null;
  longitude: number | null;
  sourceId: string | null;
}
/** A Stream's fields beyond its URL and title, as the source gives them. */
export interface StreamDetail {
  publisher: string | null;
  typeId: string | null;
  typeName: string | null;
  priority: number | null;
  language: string | null;
  /** 1 or 0 as the source says; trusted only while the Launch's webcast is on. */
  live: number | null;
  startTime: string | null;
  endTime: string | null;
}
const STREAM_DETAIL_COLUMNS: Record<keyof StreamDetail, string> = {
  publisher: "publisher",
  typeId: "type_id",
  typeName: "type_name",
  priority: "priority",
  language: "language",
  live: "live",
  startTime: "start_time",
  endTime: "end_time",
};
const STREAM_DETAIL_KEYS = Object.keys(STREAM_DETAIL_COLUMNS) as (keyof StreamDetail)[];
export interface Stream extends StreamDetail {
  id: number;
  url: string;
  title: string | null;
}
/** What a Reference links to: an official page, a Wikipedia article, or a map (of a Pad). */
export type ReferenceKind = "official" | "wikipedia" | "map";
/** What the linked page is about: the Launch itself, or something it involves. */
export type ReferenceAbout = "launch" | "rocket" | "agency" | "pad" | "program";
/** What a Reference says about its page. Each is null when the source did not say. */
export interface ReferenceDetails {
  title: string | null;
  kind: ReferenceKind | null;
  about: ReferenceAbout | null;
  aboutName: string | null;
}
export interface Reference extends ReferenceDetails {
  id: number;
  url: string;
}
export interface Fact {
  id: number;
  subject: Subject;
  key: string;
  value: string;
  /** Human-readable evidence assembled from what the fact was derived from. */
  evidence: string | null;
}

export type NewLaunch = { type: "launch"; name: string } & Partial<Omit<Launch, "id" | "name">>;
export type NewItem =
  | NewLaunch
  | { type: "pad"; name: string; latitude?: number | null; longitude?: number | null; sourceId?: string | null }
  | ({ type: "stream"; url: string; title?: string | null } & Partial<StreamDetail>)
  | ({ type: "reference"; url: string } & Partial<ReferenceDetails>);

type ItemMap = { launch: Launch; pad: Pad; stream: Stream; reference: Reference };
export type ItemType = keyof ItemMap;

export interface Stored<T> {
  item: T;
  /** The id of this record's Provenance entity; use it in `derivedFrom`. */
  entityId: number;
  provenance: Provenance;
}
export interface ReadOptions {
  /** Default false: Unverified is excluded by class alone. */
  includeUnverified?: boolean;
}

export class DomainError extends Error {
  override name = "DomainError";
}

const FROZEN_STATUS = "Scrubbed";

// ---------- provenance ----------

async function writeProvenance(
  db: D1Database,
  kind: string,
  prov: ProvenanceInput,
): Promise<number> {
  if (prov.class === "Derived") {
    if (prov.derivedFrom.length === 0) {
      throw new DomainError("A Derived record needs at least one record it was derived from");
    }
    for (const id of prov.derivedFrom) {
      const found = await db.prepare("SELECT 1 AS x FROM prov_entity WHERE id = ?").bind(id).first();
      if (!found) throw new DomainError(`Derived from unknown record ${id}`);
    }
  }
  const activityId = await writeActivity(db, prov);
  const row = await db
    .prepare("INSERT INTO prov_entity (kind, class, activity_id) VALUES (?, ?, ?) RETURNING id")
    .bind(kind, prov.class, activityId)
    .first<{ id: number }>();
  const entityId = row!.id;
  if (prov.class === "Derived") {
    for (const source of new Set(prov.derivedFrom)) {
      await db
        .prepare("INSERT INTO prov_derivation (entity_id, source_entity_id) VALUES (?, ?)")
        .bind(entityId, source)
        .run();
    }
  }
  return entityId;
}

async function writeActivity(db: D1Database, prov: ProvenanceInput): Promise<number> {
  const [kind, name, version] =
    prov.class === "Derived"
      ? (["rule", prov.rule, prov.ruleVersion] as const)
      : (["source", prov.source, ""] as const);
  await db
    .prepare("INSERT OR IGNORE INTO prov_agent (kind, name, version) VALUES (?, ?, ?)")
    .bind(kind, name, version)
    .run();
  const agent = await db
    .prepare("SELECT id FROM prov_agent WHERE kind = ? AND name = ? AND version = ?")
    .bind(kind, name, version)
    .first<{ id: number }>();
  const activity = await db
    .prepare(
      "INSERT INTO prov_activity (agent_id, method, retrieved_at, source_url) VALUES (?, ?, ?, ?) RETURNING id",
    )
    .bind(agent!.id, prov.method, prov.retrievedAt, prov.sourceUrl ?? null)
    .first<{ id: number }>();
  return activity!.id;
}

interface ProvRow {
  p_entity_id: number;
  p_class: ProvenanceClass;
  p_agent_kind: "source" | "rule";
  p_agent_name: string;
  p_agent_version: string;
  p_retrieved_at: string;
  p_method: string;
  p_source_url: string | null;
}
const PROV_COLUMNS = `
  e.id AS p_entity_id, e.class AS p_class,
  ag.kind AS p_agent_kind, ag.name AS p_agent_name, ag.version AS p_agent_version,
  ac.retrieved_at AS p_retrieved_at, ac.method AS p_method, ac.source_url AS p_source_url`;
const PROV_JOINS = `
  JOIN prov_entity e ON e.id = X.entity_id
  JOIN prov_activity ac ON ac.id = e.activity_id
  JOIN prov_agent ag ON ag.id = ac.agent_id`;
const provJoins = (table: string) => PROV_JOINS.replace("X.", `${table}.`);

async function toProvenance(db: D1Database, r: ProvRow): Promise<Provenance> {
  return {
    class: r.p_class,
    agent: { kind: r.p_agent_kind, name: r.p_agent_name, version: r.p_agent_version },
    retrievedAt: r.p_retrieved_at,
    method: r.p_method,
    sourceUrl: r.p_source_url,
    derivedFrom: await derivedFrom(db, r.p_entity_id),
  };
}

async function derivedFrom(db: D1Database, entityId: number): Promise<number[]> {
  const { results } = await db
    .prepare("SELECT source_entity_id AS id FROM prov_derivation WHERE entity_id = ? ORDER BY source_entity_id")
    .bind(entityId)
    .all<{ id: number }>();
  return results.map((r) => r.id);
}

// ---------- existence checks ----------

async function exists(db: D1Database, table: ItemType, id: number): Promise<boolean> {
  const row = await db.prepare(`SELECT 1 AS x FROM ${table} WHERE id = ?`).bind(id).first();
  return row !== null;
}

async function requireSubject(db: D1Database, subject: Subject): Promise<void> {
  if (subject.type !== "launch" || !(await exists(db, "launch", subject.id))) {
    throw new DomainError(`Subject ${subject.type} ${subject.id} does not exist`);
  }
}

// ---------- writing items ----------

async function recordItem(db: D1Database, item: NewItem, prov: ProvenanceInput): Promise<{ id: number; entityId: number }> {
  if (item.type === "launch" && item.padId != null && !(await exists(db, "pad", item.padId))) {
    throw new DomainError(`Pad ${item.padId} does not exist`);
  }
  const entityId = await writeProvenance(db, item.type, prov);
  let row: { id: number } | null;
  switch (item.type) {
    case "launch": {
      const keys = (Object.keys(LAUNCH_COLUMNS) as (keyof Launch)[]).filter((k) => k !== "id");
      row = await db
        .prepare(
          `INSERT INTO launch (entity_id, ${keys.map((k) => LAUNCH_COLUMNS[k]).join(", ")})
           VALUES (?, ${keys.map(() => "?").join(", ")}) RETURNING id`,
        )
        .bind(entityId, ...keys.map((k) => (item as Record<string, unknown>)[k] ?? null))
        .first();
      break;
    }
    case "pad":
      row = await db
        .prepare("INSERT INTO pad (entity_id, name, latitude, longitude, source_id) VALUES (?, ?, ?, ?, ?) RETURNING id")
        .bind(entityId, item.name, item.latitude ?? null, item.longitude ?? null, item.sourceId ?? null)
        .first();
      break;
    case "stream": {
      const columns = STREAM_DETAIL_KEYS.map((k) => STREAM_DETAIL_COLUMNS[k]);
      row = await db
        .prepare(
          `INSERT INTO stream (entity_id, url, title, hidden_reason, ${columns.join(", ")})
           VALUES (?, ?, ?, ?, ${columns.map(() => "?").join(", ")}) RETURNING id`,
        )
        // The hide rule applies to every Stream, however it came to us.
        .bind(entityId, item.url, item.title ?? null, hiddenReason(item.url), ...STREAM_DETAIL_KEYS.map((k) => item[k] ?? null))
        .first();
      break;
    }
    case "reference":
      row = await db
        .prepare(
          "INSERT INTO reference (entity_id, url, title, kind, about, about_name) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
        )
        .bind(entityId, item.url, item.title ?? null, item.kind ?? null, item.about ?? null, item.aboutName ?? null)
        .first();
      break;
  }
  return { id: row!.id, entityId };
}

/** Record an item a source states outright. */
export function recordAssertion(db: D1Database, item: NewItem, prov: AssertedInput) {
  return recordItem(db, item, prov);
}

/** Record an item the app concluded by a rule, linked to the records it came from. */
export function recordDerivation(db: D1Database, item: NewItem, prov: DerivedInput) {
  return recordItem(db, item, prov);
}

/** Record an item backed by neither an assertion nor a rule. Hidden from default reads. */
export function recordUnverified(db: D1Database, item: NewItem, prov: UnverifiedInput) {
  return recordItem(db, item, prov);
}

/**
 * Attach a Stream or Reference to a subject; the attachment carries its own Provenance, including
 * the fields of the source's record the item was seen in, where the source is such a record.
 */
export async function attach(
  db: D1Database,
  subject: Subject,
  item: { type: "stream" | "reference"; id: number },
  prov: ProvenanceInput,
  fields: string[] = [],
): Promise<{ id: number; entityId: number }> {
  await requireSubject(db, subject);
  if (!(await exists(db, item.type, item.id))) {
    throw new DomainError(`${item.type} ${item.id} does not exist`);
  }
  const entityId = await writeProvenance(db, "attachment", prov);
  const row = await db
    .prepare(
      "INSERT INTO attachment (entity_id, subject_type, subject_id, item_type, item_id) VALUES (?, ?, ?, ?, ?) RETURNING id",
    )
    .bind(entityId, subject.type, subject.id, item.type, item.id)
    .first<{ id: number }>();
  await addAttachmentFields(db, row!.id, fields);
  return { id: row!.id, entityId };
}

/** Record further fields an attached item was seen in. Fields already recorded are left alone. */
export async function addAttachmentFields(db: D1Database, attachmentId: number, fields: string[]): Promise<void> {
  for (const field of fields) {
    await db
      .prepare("INSERT OR IGNORE INTO attachment_field (attachment_id, field) VALUES (?, ?)")
      .bind(attachmentId, field)
      .run();
  }
}

/**
 * Withdraw an attachment its source no longer lists: kept for history, hidden from reads. `prov` is
 * the retrieval that showed it gone.
 */
export async function withdrawAttachment(db: D1Database, attachmentId: number, prov: AssertedInput | DerivedInput): Promise<void> {
  const activityId = await writeActivity(db, prov);
  await db
    .prepare("UPDATE attachment SET withdrawn_activity_id = ? WHERE id = ? AND withdrawn_activity_id IS NULL")
    .bind(activityId, attachmentId)
    .run();
}

/** A withdrawn attachment its source lists again is current again. */
export async function reinstateAttachment(db: D1Database, attachmentId: number): Promise<void> {
  await db.prepare("UPDATE attachment SET withdrawn_activity_id = NULL WHERE id = ?").bind(attachmentId).run();
}

/** Record an inferred fact about a subject (for example status "Scrubbed"). Always Derived. */
export async function recordInferredFact(
  db: D1Database,
  subject: Subject,
  fact: { key: string; value: string; evidence?: string | null },
  prov: DerivedInput,
): Promise<{ id: number; entityId: number }> {
  await requireSubject(db, subject);
  const entityId = await writeProvenance(db, "fact", prov);
  const row = await db
    .prepare(
      "INSERT INTO fact (entity_id, subject_type, subject_id, key, value, evidence) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
    )
    .bind(entityId, subject.type, subject.id, fact.key, fact.value, fact.evidence ?? null)
    .first<{ id: number }>();
  return { id: row!.id, entityId };
}

/** Set a Launch's previous Launch (a scrubbed try). At most one; the link has its own Provenance. */
export async function setPreviousLaunch(
  db: D1Database,
  launchId: number,
  previousLaunchId: number,
  prov: ProvenanceInput,
): Promise<{ entityId: number }> {
  if (launchId === previousLaunchId) throw new DomainError("A Launch cannot be its own previous Launch");
  for (const id of [launchId, previousLaunchId]) {
    if (!(await exists(db, "launch", id))) throw new DomainError(`Launch ${id} does not exist`);
  }
  const already = await db.prepare("SELECT 1 AS x FROM launch_previous WHERE launch_id = ?").bind(launchId).first();
  if (already) throw new DomainError(`Launch ${launchId} already has a previous Launch`);
  const entityId = await writeProvenance(db, "previous_launch", prov);
  await db
    .prepare("INSERT INTO launch_previous (launch_id, previous_launch_id, entity_id) VALUES (?, ?, ?)")
    .bind(launchId, previousLaunchId, entityId)
    .run();
  return { entityId };
}

export type LaunchPatch = { [K in keyof Omit<Launch, "id">]?: Launch[K] | null };

/**
 * Apply an asserted update to a Launch. A missing (undefined or null) field never erases a stored
 * value; a detail field the source explicitly emptied is erased only when listed in `clear`. Target time (with its precision) and status keep the replaced value in history. Once a
 * Launch is Scrubbed (as a status, or by an inferred fact) its target time and status never change again.
 */
/** Detail fields a source can explicitly empty. Name, Pad, source id, target time and status cannot. */
export type ClearableLaunchField = Exclude<LaunchDetailKey, "name" | "padId" | "sourceId">;

/** Merge an asserted patch onto a Launch using updateLaunch's null-preserving + explicit-clear rules. */
export function mergeLaunch(current: Launch, patch: LaunchPatch, clear: ClearableLaunchField[] = []): Launch {
  const cleared = new Set<string>(clear);
  const next = { ...current } as Record<string, unknown>;
  for (const key of Object.keys(LAUNCH_COLUMNS) as (keyof Launch)[]) {
    if (key === "id") continue;
    next[key] = patch[key] ?? (cleared.has(key) ? null : current[key]);
  }
  return next as unknown as Launch;
}

/** Merge an asserted patch onto a Pad using updatePad's null-preserving rules. */
export function mergePad(current: Pad, patch: PadPatch): Pad {
  return {
    ...current,
    name: patch.name ?? current.name,
    latitude: patch.latitude ?? current.latitude,
    longitude: patch.longitude ?? current.longitude,
  };
}

export async function updateLaunch(
  db: D1Database,
  launchId: number,
  patch: LaunchPatch,
  prov: AssertedInput,
  options: { clear?: ClearableLaunchField[] } = {},
): Promise<boolean> {
  const row = await db
    .prepare(
      `SELECT l.*, e.activity_id AS activity_id FROM launch l JOIN prov_entity e ON e.id = l.entity_id WHERE l.id = ?`,
    )
    .bind(launchId)
    .first<Record<string, unknown> & { entity_id: number; activity_id: number; pad_id: number | null }>();
  if (!row) throw new DomainError(`Launch ${launchId} does not exist`);

  const current = mapItem("launch", row as unknown as Row);
  const next = mergeLaunch(current, patch, options.clear);
  const timeChanged = next.targetTime !== current.targetTime || next.targetTimePrecision !== current.targetTimePrecision;
  const statusChanged = next.status !== current.status;
  const detailKeys = Object.keys(LAUNCH_DETAIL_COLUMNS) as LaunchDetailKey[];
  const otherChanged = detailKeys.some((k) => next[k] !== current[k]);
  if (!timeChanged && !statusChanged && !otherChanged) return false;

  if ((timeChanged || statusChanged) && (current.status === FROZEN_STATUS || (await scrubbedAmong(db, [launchId])).has(launchId))) {
    throw new DomainError(`Launch ${launchId} is Scrubbed; its target time and status cannot change`);
  }
  if (next.padId !== current.padId && next.padId !== null && !(await exists(db, "pad", next.padId))) {
    throw new DomainError(`Pad ${next.padId} does not exist`);
  }

  const activityId = await writeActivity(db, prov);
  const keys = (Object.keys(LAUNCH_COLUMNS) as (keyof Launch)[]).filter((k) => k !== "id");
  const stmts: D1PreparedStatement[] = [];
  if (timeChanged) {
    stmts.push(
      db
        .prepare("INSERT INTO launch_history (launch_id, field, value, precision, activity_id) VALUES (?, 'target_time', ?, ?, ?)")
        .bind(launchId, current.targetTime, current.targetTimePrecision, row.activity_id),
    );
  }
  if (statusChanged) {
    stmts.push(
      db
        .prepare("INSERT INTO launch_history (launch_id, field, value, activity_id) VALUES (?, 'status', ?, ?)")
        .bind(launchId, current.status, row.activity_id),
    );
  }
  stmts.push(
    db.prepare("UPDATE prov_entity SET activity_id = ? WHERE id = ?").bind(activityId, row.entity_id),
    db
      .prepare(`UPDATE launch SET ${keys.map((k) => `${LAUNCH_COLUMNS[k]} = ?`).join(", ")} WHERE id = ?`)
      .bind(...keys.map((k) => next[k]), launchId),
  );
  await db.batch(stmts);
  return true;
}

/**
 * Apply an asserted update to a Launch and return both whether anything changed and the resulting
 * Launch values, so callers never duplicate null-preserving merge logic (#217).
 */
export async function applyLaunchUpdate(
  db: D1Database,
  current: Launch,
  patch: LaunchPatch,
  prov: AssertedInput,
  options: { clear?: ClearableLaunchField[] } = {},
): Promise<{ updated: boolean; launch: Launch }> {
  const updated = await updateLaunch(db, current.id, patch, prov, options);
  return { updated, launch: updated ? mergeLaunch(current, patch, options.clear) : current };
}

/**
 * Create a Pad or update an existing one when its fields changed, returning the resulting Pad (#217).
 */
export async function upsertPad(
  db: D1Database,
  sourceId: string,
  fields: { name: string; latitude: number | null; longitude: number | null },
  prov: AssertedInput,
  known?: Pad,
): Promise<Pad> {
  if (known) {
    if (padPatchChanges(known, fields)) await updatePad(db, known.id, fields, prov);
    return mergePad(known, fields);
  }
  const { id } = await recordAssertion(db, { type: "pad", sourceId, ...fields }, prov);
  return { id, sourceId, ...fields };
}

/**
 * Mark a held Launch Scrubbed with a Derived fact, reading only its `entity_id` without a full
 * Provenance join (#6, #217).
 */
export async function recordScrubFact(
  db: D1Database,
  launchId: number,
  evidence: string,
  buildProv: (launchEntityId: number) => DerivedInput,
): Promise<{ id: number; entityId: number }> {
  const row = await db.prepare("SELECT entity_id FROM launch WHERE id = ?").bind(launchId).first<{ entity_id: number }>();
  if (!row) throw new DomainError(`Launch ${launchId} does not exist`);
  return recordInferredFact(db, { type: "launch", id: launchId }, { key: "status", value: FROZEN_STATUS, evidence }, buildProv(row.entity_id));
}

/**
 * Record the next try of a scrubbed Launch and link it back to the scrubbed try in one operation,
 * avoiding extra read round-trips when the scrub fact's `entityId` is already in hand (#217).
 */
export async function createLaunchRetry(
  db: D1Database,
  item: NewLaunch,
  scrubbedLaunchId: number,
  assertProv: AssertedInput,
  buildLinkProv: (scrubFactEntityId: number, newLaunchEntityId: number) => DerivedInput,
  knownScrubFactEntityId?: number,
): Promise<{ id: number; entityId: number }> {
  const created = await recordAssertion(db, item, assertProv);
  let scrubEntityId = knownScrubFactEntityId;
  if (scrubEntityId === undefined) {
    const row = await db
      .prepare(
        "SELECT entity_id FROM fact WHERE subject_type = 'launch' AND subject_id = ? AND key = 'status' AND value = ? ORDER BY id LIMIT 1",
      )
      .bind(scrubbedLaunchId, FROZEN_STATUS)
      .first<{ entity_id: number }>();
    if (!row) throw new DomainError(`Scrubbed Launch ${scrubbedLaunchId} has no Scrubbed fact`);
    scrubEntityId = row.entity_id;
  }
  await setPreviousLaunch(db, created.id, scrubbedLaunchId, buildLinkProv(scrubEntityId, created.entityId));
  return created;
}

export type PadPatch = { name?: string | null; latitude?: number | null; longitude?: number | null };

/**
 * Apply an asserted update to a Pad. Fields hold only their latest value; a missing field never
 * erases a stored one. Nothing is written when nothing changed.
 */
export async function updatePad(db: D1Database, padId: number, patch: PadPatch, prov: AssertedInput): Promise<void> {
  const row = await db
    .prepare("SELECT id, entity_id, name, latitude, longitude, source_id FROM pad WHERE id = ?")
    .bind(padId)
    .first<{ id: number; entity_id: number; name: string; latitude: number | null; longitude: number | null; source_id: string | null }>();
  if (!row) throw new DomainError(`Pad ${padId} does not exist`);
  const current: Pad = { id: row.id, name: row.name, latitude: row.latitude, longitude: row.longitude, sourceId: row.source_id };
  const next = mergePad(current, patch);
  if (!padPatchChanges(current, next)) return;
  const activityId = await writeActivity(db, prov);
  await db.batch([
    db.prepare("UPDATE prov_entity SET activity_id = ? WHERE id = ?").bind(activityId, row.entity_id),
    db
      .prepare("UPDATE pad SET name = ?, latitude = ?, longitude = ? WHERE id = ?")
      .bind(next.name, next.latitude, next.longitude, padId),
  ]);
}

export type StreamFields = { title: string | null } & StreamDetail;

/**
 * Replace a Stream's fields with what the source now says; they hold only their latest value.
 * Nothing is written when nothing changed.
 */
export async function updateStream(db: D1Database, stream: Stream, next: StreamFields, prov: AssertedInput): Promise<void> {
  const keys = ["title", ...STREAM_DETAIL_KEYS] as const;
  if (keys.every((k) => stream[k] === next[k])) return;
  const activityId = await writeActivity(db, prov);
  const columns = ["title", ...STREAM_DETAIL_KEYS.map((k) => STREAM_DETAIL_COLUMNS[k])];
  await db.batch([
    db.prepare("UPDATE prov_entity SET activity_id = ? WHERE id = (SELECT entity_id FROM stream WHERE id = ?)").bind(activityId, stream.id),
    db
      .prepare(`UPDATE stream SET ${columns.map((c) => `${c} = ?`).join(", ")} WHERE id = ?`)
      .bind(...keys.map((k) => next[k]), stream.id),
  ]);
}

/**
 * Synchronise a Launch's complete Asserted stream list from a source (ADR-0006, #217): one Stream
 * per distinct URL, updated in place, reinstated if previously withdrawn, and withdrawn if no longer listed.
 */
export async function syncAssertedStreams(
  db: D1Database,
  launchId: number,
  list: Array<{ url: string } & StreamFields>,
  prov: AssertedInput,
): Promise<void> {
  const held = await streamsAssertedBy(db, launchId, prov.source);
  const byUrl = new Map<string, { url: string } & StreamFields>();
  for (const s of list) if (!byUrl.has(s.url)) byUrl.set(s.url, s);

  for (const { url, ...fields } of byUrl.values()) {
    const old = held.get(url);
    if (!old) {
      const { id } = await recordAssertion(db, { type: "stream", url, ...fields }, prov);
      await attach(db, { type: "launch", id: launchId }, { type: "stream", id }, prov);
      continue;
    }
    await updateStream(db, old.stream, fields, prov);
    if (old.withdrawn) await reinstateAttachment(db, old.attachmentId);
  }
  for (const [url, { attachmentId, withdrawn }] of held) {
    if (!withdrawn && !byUrl.has(url)) await withdrawAttachment(db, attachmentId, prov);
  }
}

/** Apply an asserted change to what a Reference says about its page. */
export async function updateReference(
  db: D1Database,
  referenceId: number,
  details: ReferenceDetails,
  prov: AssertedInput,
): Promise<void> {
  const row = await db
    .prepare("SELECT entity_id FROM reference WHERE id = ?")
    .bind(referenceId)
    .first<{ entity_id: number }>();
  if (!row) throw new DomainError(`Reference ${referenceId} does not exist`);
  const activityId = await writeActivity(db, prov);
  await db.batch([
    db.prepare("UPDATE prov_entity SET activity_id = ? WHERE id = ?").bind(activityId, row.entity_id),
    db
      .prepare("UPDATE reference SET title = ?, kind = ?, about = ?, about_name = ? WHERE id = ?")
      .bind(details.title, details.kind, details.about, details.aboutName, referenceId),
  ]);
}

export interface AssertedReferenceInput {
  key: string;
  url: string;
  details: ReferenceDetails;
  fields: string[];
}

const sameReferenceDetails = (a: ReferenceDetails, b: ReferenceDetails) =>
  a.title === b.title && a.kind === b.kind && a.about === b.about && a.aboutName === b.aboutName;

/**
 * Synchronise a Launch's Asserted References from a response (#10, #217): attaches new References,
 * merges newly-observed fields, updates changed details, and (when `withdrawMissing` is true)
 * withdraws any stored Reference whose source fields were all spoken for by this response.
 */
export async function syncAssertedReferences(
  db: D1Database,
  launchId: number,
  pages: AssertedReferenceInput[],
  existing: Map<string, AssertedReference>,
  reportedFields: Set<string>,
  withdrawMissing: boolean,
  prov: AssertedInput,
): Promise<void> {
  const remaining = new Map(existing);
  for (const page of pages) {
    const old = remaining.get(page.key);
    remaining.delete(page.key);
    if (!old) {
      const { id } = await recordAssertion(db, { type: "reference", url: page.url, ...page.details }, prov);
      await attach(db, { type: "launch", id: launchId }, { type: "reference", id }, prov, page.fields);
      continue;
    }
    await addAttachmentFields(db, old.attachmentId, page.fields.filter((f) => !old.fields.includes(f)));
    if (!sameReferenceDetails(old, page.details)) await updateReference(db, old.referenceId, page.details, prov);
  }
  if (!withdrawMissing) return;
  for (const gone of remaining.values()) {
    if (gone.fields.length > 0 && gone.fields.every((f) => reportedFields.has(f))) {
      await withdrawAttachment(db, gone.attachmentId, prov);
    }
  }
}

/** What is stored of a Launch's rocket: each part as JSON text, null if never seen (#60, ADR-0008). */
export interface StoredRocketDetail {
  vehicle: string | null;
  boosters: string | null;
  /** The spacecraft stages that land (#177). */
  spacecraft: string | null;
}

/** The stored rocket detail of each of the given Launches that has any. */
export async function rocketDetailsFor(db: D1Database, launchIds: number[]): Promise<Map<number, StoredRocketDetail>> {
  const out = new Map<number, StoredRocketDetail>();
  for (let i = 0; i < launchIds.length; i += 90) {
    const chunk = launchIds.slice(i, i + 90);
    const { results } = await db
      .prepare(`SELECT launch_id, vehicle, boosters, spacecraft FROM launch_rocket_detail WHERE launch_id IN (${chunk.map(() => "?").join(", ")})`)
      .bind(...chunk)
      .all<{ launch_id: number; vehicle: string | null; boosters: string | null; spacecraft: string | null }>();
    for (const r of results) out.set(r.launch_id, { vehicle: r.vehicle, boosters: r.boosters, spacecraft: r.spacecraft });
  }
  return out;
}

/** Replace a Launch's rocket detail with what the source now says, recording the retrieval it came from. */
export async function setRocketDetail(db: D1Database, launchId: number, next: StoredRocketDetail, prov: AssertedInput): Promise<void> {
  const activityId = await writeActivity(db, prov);
  await db
    .prepare(
      `INSERT INTO launch_rocket_detail (launch_id, vehicle, boosters, spacecraft, activity_id) VALUES (?, ?, ?, ?, ?)
       ON CONFLICT (launch_id) DO UPDATE SET vehicle = excluded.vehicle, boosters = excluded.boosters, spacecraft = excluded.spacecraft,
         activity_id = excluded.activity_id`,
    )
    .bind(launchId, next.vehicle, next.boosters, next.spacecraft, activityId)
    .run();
}

/** Merge and store a Launch's rocket detail, writing nothing when unchanged or all parts are null (#60, #217). */
export async function syncRocketDetail(
  db: D1Database,
  launchId: number,
  seen: { vehicle: unknown | null; boosters: unknown | null; spacecraft: unknown | null },
  before: StoredRocketDetail | undefined,
  prov: AssertedInput,
): Promise<boolean> {
  const next: StoredRocketDetail = {
    vehicle: seen.vehicle ? JSON.stringify(seen.vehicle) : (before?.vehicle ?? null),
    boosters: seen.boosters ? JSON.stringify(seen.boosters) : (before?.boosters ?? null),
    spacecraft: seen.spacecraft ? JSON.stringify(seen.spacecraft) : (before?.spacecraft ?? null),
  };
  if (
    next.vehicle === (before?.vehicle ?? null) &&
    next.boosters === (before?.boosters ?? null) &&
    next.spacecraft === (before?.spacecraft ?? null)
  ) {
    return false;
  }
  if (next.vehicle === null && next.boosters === null && next.spacecraft === null) return false;
  await setRocketDetail(db, launchId, next, prov);
  return true;
}

/** The stored timeline (a JSON list of steps) of each of the given Launches that has one (#107). */
export async function timelinesFor(db: D1Database, launchIds: number[]): Promise<Map<number, string>> {
  const out = new Map<number, string>();
  for (let i = 0; i < launchIds.length; i += 90) {
    const chunk = launchIds.slice(i, i + 90);
    const { results } = await db
      .prepare(`SELECT launch_id, steps FROM launch_timeline WHERE launch_id IN (${chunk.map(() => "?").join(", ")})`)
      .bind(...chunk)
      .all<{ launch_id: number; steps: string }>();
    for (const r of results) out.set(r.launch_id, r.steps);
  }
  return out;
}

/** Replace a Launch's timeline with what the source now says, recording the retrieval it came from and how many steps could not be read. */
export async function setTimeline(db: D1Database, launchId: number, steps: string, dropped: number, prov: AssertedInput): Promise<void> {
  const activityId = await writeActivity(db, prov);
  await db
    .prepare(
      `INSERT INTO launch_timeline (launch_id, steps, dropped, activity_id) VALUES (?, ?, ?, ?)
       ON CONFLICT (launch_id) DO UPDATE SET steps = excluded.steps, dropped = excluded.dropped, activity_id = excluded.activity_id`,
    )
    .bind(launchId, steps, dropped, activityId)
    .run();
}

/** Store a Launch's timeline only when its serialised steps changed (#107, #217). */
export async function syncTimeline(
  db: D1Database,
  launchId: number,
  steps: unknown[],
  dropped: number,
  beforeStepsJson: string | undefined,
  prov: AssertedInput,
): Promise<boolean> {
  const json = JSON.stringify(steps);
  if (json === beforeStepsJson) return false;
  await setTimeline(db, launchId, json, dropped, prov);
  return true;
}

// ---------- reading ----------

const ITEM_SQL: Record<ItemType, string> = {
  launch: Object.values(LAUNCH_COLUMNS)
    .map((c) => `t.${c}`)
    .join(", "),
  pad: "t.id, t.name, t.latitude, t.longitude, t.source_id",
  stream: ["t.id", "t.url", "t.title", ...Object.values(STREAM_DETAIL_COLUMNS).map((c) => `t.${c}`)].join(", "),
  reference: "t.id, t.url, t.title, t.kind, t.about, t.about_name",
};

type Row = Record<string, unknown> & ProvRow;

function mapItem<K extends ItemType>(type: K, r: Row): ItemMap[K] {
  const id = r.id as number;
  switch (type) {
    case "launch":
      return Object.fromEntries(
        Object.entries(LAUNCH_COLUMNS).map(([key, column]) => [key, r[column] ?? null]),
      ) as unknown as ItemMap[K];
    case "pad":
      return { id, name: r.name, latitude: r.latitude, longitude: r.longitude, sourceId: r.source_id } as ItemMap[K];
    case "stream":
      return {
        id,
        url: r.url,
        title: r.title,
        ...Object.fromEntries(STREAM_DETAIL_KEYS.map((k) => [k, r[STREAM_DETAIL_COLUMNS[k]] ?? null])),
      } as ItemMap[K];
    case "reference":
      return { id, url: r.url, title: r.title, kind: r.kind, about: r.about, aboutName: r.about_name } as ItemMap[K];
    default:
      return { id, url: r.url, title: r.title } as ItemMap[K];
  }
}

async function toStored<K extends ItemType>(db: D1Database, type: K, r: Row): Promise<Stored<ItemMap[K]>> {
  return { item: mapItem(type, r), entityId: r.p_entity_id, provenance: await toProvenance(db, r) };
}

/** Read an item with its Provenance. Unverified items read as null unless requested. */
export async function getItem<K extends ItemType>(
  db: D1Database,
  type: K,
  id: number,
  options: ReadOptions = {},
): Promise<Stored<ItemMap[K]> | null> {
  const r = await db
    .prepare(`SELECT ${ITEM_SQL[type]}, ${PROV_COLUMNS} FROM ${type} t ${provJoins("t")} WHERE t.id = ?`)
    .bind(id)
    .first<Row>();
  if (!r) return null;
  if (r.p_class === "Unverified" && !options.includeUnverified) return null;
  return toStored(db, type, r);
}

/** D1 allows 100 bound values a query, so `IN` lists are queried in slices. */
function chunks<T>(values: T[]): T[][] {
  const out: T[][] = [];
  for (let i = 0; i < values.length; i += 90) out.push(values.slice(i, i + 90));
  return out;
}

/** The Launches among `launchIds` marked Scrubbed by an inferred fact. */
export async function scrubbedAmong(db: D1Database, launchIds: number[]): Promise<Set<number>> {
  const out = new Set<number>();
  for (const chunk of chunks(launchIds)) {
    const { results } = await db
      .prepare(
        `SELECT DISTINCT subject_id FROM fact WHERE subject_type = 'launch' AND key = 'status' AND value = ?
         AND subject_id IN (${chunk.map(() => "?").join(", ")})`,
      )
      .bind(FROZEN_STATUS, ...chunk)
      .all<{ subject_id: number }>();
    for (const r of results) out.add(r.subject_id);
  }
  return out;
}

/** The live Launch for a source identifier: the latest Launch sharing it. */
export async function liveLaunchForSource(db: D1Database, sourceId: string): Promise<Stored<Launch> | null> {
  const row = await db
    .prepare("SELECT id FROM launch WHERE source_id = ? ORDER BY id DESC LIMIT 1")
    .bind(sourceId)
    .first<{ id: number }>();
  return row ? getItem(db, "launch", row.id, { includeUnverified: true }) : null;
}

/** Whether applying `patch` (and `clear`) to `current` would change anything, by updateLaunch's rules. */
export function launchPatchChanges(current: Launch, patch: LaunchPatch, clear: ClearableLaunchField[] = []): boolean {
  const next = mergeLaunch(current, patch, clear);
  return (Object.keys(LAUNCH_COLUMNS) as (keyof Launch)[]).some((k) => k !== "id" && next[k] !== current[k]);
}

/** Whether applying `patch` to `current` would change anything, by updatePad's rules. */
export function padPatchChanges(current: Pad, patch: PadPatch): boolean {
  const next = mergePad(current, patch);
  return next.name !== current.name || next.latitude !== current.latitude || next.longitude !== current.longitude;
}

async function bySource<K extends "launch" | "pad">(
  db: D1Database,
  type: K,
  sourceIds: string[],
): Promise<Map<string, ItemMap[K]>> {
  const out = new Map<string, ItemMap[K]>();
  for (const chunk of chunks([...new Set(sourceIds)])) {
    const { results } = await db
      .prepare(
        `SELECT ${ITEM_SQL[type]} FROM ${type} t WHERE t.source_id IN (${chunk.map(() => "?").join(", ")})
         AND t.id = (SELECT MAX(id) FROM ${type} WHERE source_id = t.source_id)`,
      )
      .bind(...chunk)
      .all<Row>();
    for (const r of results) out.set(r.source_id as string, mapItem(type, r));
  }
  return out;
}

/** The live Launch (latest sharing the identifier) for each source identifier we hold. */
export function liveLaunchesForSources(db: D1Database, sourceIds: string[]): Promise<Map<string, Launch>> {
  return bySource(db, "launch", sourceIds);
}

/**
 * The active (live and not Scrubbed — neither by asserted status nor by an inferred fact) Launch
 * for each source identifier we hold, in a single D1 query per chunk (#217).
 */
export async function activeLaunchesForSources(db: D1Database, sourceIds: string[]): Promise<Map<string, Launch>> {
  const out = new Map<string, Launch>();
  for (const chunk of chunks([...new Set(sourceIds)])) {
    const { results } = await db
      .prepare(
        `SELECT ${ITEM_SQL.launch} FROM launch t
         WHERE t.source_id IN (${chunk.map(() => "?").join(", ")})
           AND t.id = (SELECT MAX(id) FROM launch WHERE source_id = t.source_id)
           AND (t.status IS NULL OR t.status != ?)
           AND NOT EXISTS (
             SELECT 1 FROM fact f
             WHERE f.subject_type = 'launch' AND f.subject_id = t.id AND f.key = 'status' AND f.value = ?
           )`,
      )
      .bind(...chunk, FROZEN_STATUS, FROZEN_STATUS)
      .all<Row>();
    for (const r of results) out.set(r.source_id as string, mapItem("launch", r));
  }
  return out;
}

/** The Pad for each source identifier we hold. */
export function padsForSources(db: D1Database, sourceIds: string[]): Promise<Map<string, Pad>> {
  return bySource(db, "pad", sourceIds);
}

/** The Pad with a source identifier, if we hold one. */
export async function padForSource(db: D1Database, sourceId: string): Promise<Stored<Pad> | null> {
  const row = await db
    .prepare("SELECT id FROM pad WHERE source_id = ? ORDER BY id DESC LIMIT 1")
    .bind(sourceId)
    .first<{ id: number }>();
  return row ? getItem(db, "pad", row.id, { includeUnverified: true }) : null;
}

/** The chain of tries from the given Launch back to the first (newest first). */
export async function getPreviousChain(
  db: D1Database,
  launchId: number,
  options: ReadOptions = {},
): Promise<Stored<Launch>[]> {
  const chain: Stored<Launch>[] = [];
  const seen = new Set<number>();
  let current: number | null = launchId;
  while (current !== null && !seen.has(current)) {
    seen.add(current);
    const launch: Stored<Launch> | null = await getItem(db, "launch", current, options);
    if (!launch) break;
    chain.push(launch);
    const link: { previous_launch_id: number; class: ProvenanceClass } | null = await db
      .prepare(
        `SELECT lp.previous_launch_id, e.class FROM launch_previous lp
         JOIN prov_entity e ON e.id = lp.entity_id WHERE lp.launch_id = ?`,
      )
      .bind(current)
      .first();
    current = link && (link.class !== "Unverified" || options.includeUnverified) ? link.previous_launch_id : null;
  }
  return chain;
}

export interface StoredAttachment {
  id: number;
  subject: Subject;
  item: { type: "stream" | "reference"; id: number; item: Stream | Reference };
  provenance: Provenance;
  entityId: number;
  /** The fields of the source's record the item was seen in, alphabetically. */
  fields: string[];
  withdrawn: boolean;
}

/** A Reference attached to a Launch by a source's own assertion, and still listed by it. */
export interface AssertedReference extends ReferenceDetails {
  attachmentId: number;
  referenceId: number;
  url: string;
  fields: string[];
}

/**
 * The References `source` asserts for each of `launchIds`, leaving out withdrawn ones. Attachments
 * of any other origin, such as Unverified matches, are not the source's to repeat or withdraw.
 */
export async function referencesAssertedBy(
  db: D1Database,
  launchIds: number[],
  source: string,
): Promise<Map<number, AssertedReference[]>> {
  const found = new Map<number, { launchId: number; ref: AssertedReference }>();
  for (const chunk of chunks(launchIds)) {
    const { results } = await db
      .prepare(
        `SELECT a.subject_id, a.id AS attachment_id, r.id AS reference_id, r.url, r.title, r.kind, r.about,
                r.about_name, f.field
         FROM attachment a
         JOIN prov_entity e ON e.id = a.entity_id
         JOIN prov_activity ac ON ac.id = e.activity_id
         JOIN prov_agent ag ON ag.id = ac.agent_id
         JOIN reference r ON r.id = a.item_id
         LEFT JOIN attachment_field f ON f.attachment_id = a.id
         WHERE a.subject_type = 'launch' AND a.item_type = 'reference' AND a.withdrawn_activity_id IS NULL
           AND e.class = 'Asserted' AND ag.kind = 'source' AND ag.name = ?
           AND a.subject_id IN (${chunk.map(() => "?").join(", ")})
         ORDER BY a.id, f.field`,
      )
      .bind(source, ...chunk)
      .all<{
        subject_id: number;
        attachment_id: number;
        reference_id: number;
        url: string;
        title: string | null;
        kind: ReferenceKind | null;
        about: ReferenceAbout | null;
        about_name: string | null;
        field: string | null;
      }>();
    for (const r of results) {
      const entry = found.get(r.attachment_id) ?? {
        launchId: r.subject_id,
        ref: {
          attachmentId: r.attachment_id,
          referenceId: r.reference_id,
          url: r.url,
          title: r.title,
          kind: r.kind,
          about: r.about,
          aboutName: r.about_name,
          fields: [],
        },
      };
      if (r.field !== null) entry.ref.fields.push(r.field);
      found.set(r.attachment_id, entry);
    }
  }
  const out = new Map<number, AssertedReference[]>();
  for (const { launchId, ref } of found.values()) out.set(launchId, [...(out.get(launchId) ?? []), ref]);
  return out;
}

/** A Stream attached to a Launch by a source's own assertion. */
export interface AssertedStream {
  attachmentId: number;
  withdrawn: boolean;
  stream: Stream;
}

/**
 * The Streams `source` asserts for a Launch, by URL. Withdrawn ones are included: a URL listed again
 * is the same Stream. Attachments of any other origin are not the source's to change.
 */
export async function streamsAssertedBy(db: D1Database, launchId: number, source: string): Promise<Map<string, AssertedStream>> {
  const { results } = await db
    .prepare(
      `SELECT ${ITEM_SQL.stream}, a.id AS attachment_id, a.withdrawn_activity_id
       FROM attachment a
       JOIN prov_entity e ON e.id = a.entity_id
       JOIN prov_activity ac ON ac.id = e.activity_id
       JOIN prov_agent ag ON ag.id = ac.agent_id
       JOIN stream t ON t.id = a.item_id
       WHERE a.subject_type = 'launch' AND a.subject_id = ? AND a.item_type = 'stream'
         AND e.class = 'Asserted' AND ag.kind = 'source' AND ag.name = ?
       ORDER BY a.id`,
    )
    .bind(launchId, source)
    .all<Row & { attachment_id: number; withdrawn_activity_id: number | null }>();
  return new Map(
    results.map((r) => [
      r.url as string,
      { attachmentId: r.attachment_id, withdrawn: r.withdrawn_activity_id !== null, stream: mapItem("stream", r) },
    ]),
  );
}

/**
 * Attachments of a subject. Hidden when the attachment or its item is Unverified, or the attachment
 * is withdrawn, unless requested.
 */
export async function listAttachments(
  db: D1Database,
  subject: Subject,
  options: ReadOptions & { includeWithdrawn?: boolean } = {},
): Promise<StoredAttachment[]> {
  const { results } = await db
    .prepare(
      `SELECT t.id, t.item_type, t.item_id, t.withdrawn_activity_id,
              (SELECT json_group_array(field) FROM attachment_field WHERE attachment_id = t.id) AS fields,
              ${PROV_COLUMNS}
       FROM attachment t ${provJoins("t")}
       WHERE t.subject_type = ? AND t.subject_id = ? ORDER BY t.id`,
    )
    .bind(subject.type, subject.id)
    .all<Row & { item_type: "stream" | "reference"; item_id: number; withdrawn_activity_id: number | null; fields: string }>();
  const out: StoredAttachment[] = [];
  for (const r of results) {
    if (r.p_class === "Unverified" && !options.includeUnverified) continue;
    if (r.withdrawn_activity_id !== null && !options.includeWithdrawn) continue;
    const item = await getItem(db, r.item_type, r.item_id, options);
    if (!item) continue;
    out.push({
      id: r.id as number,
      subject,
      item: { type: r.item_type, id: r.item_id, item: item.item },
      provenance: await toProvenance(db, r),
      entityId: r.p_entity_id,
      fields: (JSON.parse(r.fields) as string[]).sort(),
      withdrawn: r.withdrawn_activity_id !== null,
    });
  }
  return out;
}

/** Inferred facts about a subject, with their Provenance. */
export async function listFacts(db: D1Database, subject: Subject, options: ReadOptions = {}): Promise<Stored<Fact>[]> {
  const { results } = await db
    .prepare(
      `SELECT t.id, t.key, t.value, t.evidence, ${PROV_COLUMNS} FROM fact t ${provJoins("t")}
       WHERE t.subject_type = ? AND t.subject_id = ? ORDER BY t.id`,
    )
    .bind(subject.type, subject.id)
    .all<Row & { key: string; value: string; evidence: string | null }>();
  const out: Stored<Fact>[] = [];
  for (const r of results) {
    if (r.p_class === "Unverified" && !options.includeUnverified) continue;
    out.push({
      item: { id: r.id as number, subject, key: r.key, value: r.value, evidence: r.evidence },
      entityId: r.p_entity_id,
      provenance: await toProvenance(db, r),
    });
  }
  return out;
}

export interface HistoryEntry {
  field: "target_time" | "status";
  value: string | null;
  precision: string | null;
  /** The Provenance the replaced value had. */
  provenance: Pick<Provenance, "agent" | "retrievedAt" | "method" | "sourceUrl">;
}

/** Earlier values of a Launch's target time and status, oldest first. */
export async function getLaunchHistory(db: D1Database, launchId: number): Promise<HistoryEntry[]> {
  const { results } = await db
    .prepare(
      `SELECT h.field, h.value, h.precision, ag.kind AS k, ag.name AS n, ag.version AS v,
              ac.retrieved_at, ac.method, ac.source_url
       FROM launch_history h
       JOIN prov_activity ac ON ac.id = h.activity_id
       JOIN prov_agent ag ON ag.id = ac.agent_id
       WHERE h.launch_id = ? ORDER BY h.id`,
    )
    .bind(launchId)
    .all<{
      field: "target_time" | "status";
      value: string | null;
      precision: string | null;
      k: "source" | "rule";
      n: string;
      v: string;
      retrieved_at: string;
      method: string;
      source_url: string | null;
    }>();
  return results.map((r) => ({
    field: r.field,
    value: r.value,
    precision: r.precision,
    provenance: {
      agent: { kind: r.k, name: r.n, version: r.v },
      retrievedAt: r.retrieved_at,
      method: r.method,
      sourceUrl: r.source_url,
    },
  }));
}
