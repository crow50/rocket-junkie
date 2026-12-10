// Domain module for the Provenance-aware data model (ADR-0003, ADR-0004).
// The only writer of the provenance and item tables: it checks what SQLite cannot enforce
// (attachment subjects, derivation sources, the frozen-Launch rule). Terms follow CONTEXT.md.
// Writes are sequential statements, not one transaction: the single poller is the only writer.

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
}
export interface Pad {
  id: number;
  name: string;
  latitude: number | null;
  longitude: number | null;
  sourceId: string | null;
}
export interface Stream {
  id: number;
  url: string;
  title: string | null;
}
export interface Reference {
  id: number;
  url: string;
  title: string | null;
}
export interface Fact {
  id: number;
  subject: Subject;
  key: string;
  value: string;
}

export type NewItem =
  | {
      type: "launch";
      name: string;
      targetTime?: string | null;
      targetTimePrecision?: string | null;
      status?: string | null;
      padId?: number | null;
      sourceId?: string | null;
    }
  | { type: "pad"; name: string; latitude?: number | null; longitude?: number | null; sourceId?: string | null }
  | { type: "stream"; url: string; title?: string | null }
  | { type: "reference"; url: string; title?: string | null };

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
    case "launch":
      row = await db
        .prepare(
          `INSERT INTO launch (entity_id, name, target_time, target_time_precision, status, pad_id, source_id)
           VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id`,
        )
        .bind(
          entityId,
          item.name,
          item.targetTime ?? null,
          item.targetTimePrecision ?? null,
          item.status ?? null,
          item.padId ?? null,
          item.sourceId ?? null,
        )
        .first();
      break;
    case "pad":
      row = await db
        .prepare("INSERT INTO pad (entity_id, name, latitude, longitude, source_id) VALUES (?, ?, ?, ?, ?) RETURNING id")
        .bind(entityId, item.name, item.latitude ?? null, item.longitude ?? null, item.sourceId ?? null)
        .first();
      break;
    case "stream":
    case "reference":
      row = await db
        .prepare(`INSERT INTO ${item.type} (entity_id, url, title) VALUES (?, ?, ?) RETURNING id`)
        .bind(entityId, item.url, item.title ?? null)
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

/** Attach a Stream or Reference to a subject; the attachment carries its own Provenance. */
export async function attach(
  db: D1Database,
  subject: Subject,
  item: { type: "stream" | "reference"; id: number },
  prov: ProvenanceInput,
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
  return { id: row!.id, entityId };
}

/** Record an inferred fact about a subject (for example status "Scrubbed"). Always Derived. */
export async function recordInferredFact(
  db: D1Database,
  subject: Subject,
  fact: { key: string; value: string },
  prov: DerivedInput,
): Promise<{ id: number; entityId: number }> {
  await requireSubject(db, subject);
  const entityId = await writeProvenance(db, "fact", prov);
  const row = await db
    .prepare("INSERT INTO fact (entity_id, subject_type, subject_id, key, value) VALUES (?, ?, ?, ?, ?) RETURNING id")
    .bind(entityId, subject.type, subject.id, fact.key, fact.value)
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

export interface LaunchPatch {
  name?: string | null;
  targetTime?: string | null;
  targetTimePrecision?: string | null;
  status?: string | null;
  padId?: number | null;
  sourceId?: string | null;
}

/**
 * Apply an asserted update to a Launch. A missing (undefined or null) field never erases a stored
 * value. Target time (with its precision) and status keep the replaced value in history. Once a
 * Launch is Scrubbed its target time and status never change again.
 */
export async function updateLaunch(
  db: D1Database,
  launchId: number,
  patch: LaunchPatch,
  prov: AssertedInput,
): Promise<void> {
  const row = await db
    .prepare(
      `SELECT l.*, e.activity_id AS activity_id FROM launch l JOIN prov_entity e ON e.id = l.entity_id WHERE l.id = ?`,
    )
    .bind(launchId)
    .first<{
      entity_id: number;
      activity_id: number;
      name: string;
      target_time: string | null;
      target_time_precision: string | null;
      status: string | null;
      pad_id: number | null;
      source_id: string | null;
    }>();
  if (!row) throw new DomainError(`Launch ${launchId} does not exist`);

  const next = {
    name: patch.name ?? row.name,
    target_time: patch.targetTime ?? row.target_time,
    target_time_precision: patch.targetTimePrecision ?? row.target_time_precision,
    status: patch.status ?? row.status,
    pad_id: patch.padId ?? row.pad_id,
    source_id: patch.sourceId ?? row.source_id,
  };
  const timeChanged =
    next.target_time !== row.target_time || next.target_time_precision !== row.target_time_precision;
  const statusChanged = next.status !== row.status;
  const otherChanged =
    next.name !== row.name || next.pad_id !== row.pad_id || next.source_id !== row.source_id;
  if (!timeChanged && !statusChanged && !otherChanged) return;

  if (row.status === FROZEN_STATUS && (timeChanged || statusChanged)) {
    throw new DomainError(`Launch ${launchId} is Scrubbed; its target time and status cannot change`);
  }
  if (next.pad_id !== row.pad_id && next.pad_id !== null && !(await exists(db, "pad", next.pad_id))) {
    throw new DomainError(`Pad ${next.pad_id} does not exist`);
  }

  if (timeChanged) {
    await db
      .prepare(
        "INSERT INTO launch_history (launch_id, field, value, precision, activity_id) VALUES (?, 'target_time', ?, ?, ?)",
      )
      .bind(launchId, row.target_time, row.target_time_precision, row.activity_id)
      .run();
  }
  if (statusChanged) {
    await db
      .prepare("INSERT INTO launch_history (launch_id, field, value, activity_id) VALUES (?, 'status', ?, ?)")
      .bind(launchId, row.status, row.activity_id)
      .run();
  }
  const activityId = await writeActivity(db, prov);
  await db.prepare("UPDATE prov_entity SET activity_id = ? WHERE id = ?").bind(activityId, row.entity_id).run();
  await db
    .prepare(
      `UPDATE launch SET name = ?, target_time = ?, target_time_precision = ?, status = ?, pad_id = ?, source_id = ?
       WHERE id = ?`,
    )
    .bind(
      next.name,
      next.target_time,
      next.target_time_precision,
      next.status,
      next.pad_id,
      next.source_id,
      launchId,
    )
    .run();
}

// ---------- reading ----------

const ITEM_SQL: Record<ItemType, string> = {
  launch: "t.id, t.name, t.target_time, t.target_time_precision, t.status, t.pad_id, t.source_id",
  pad: "t.id, t.name, t.latitude, t.longitude, t.source_id",
  stream: "t.id, t.url, t.title",
  reference: "t.id, t.url, t.title",
};

type Row = Record<string, unknown> & ProvRow;

function mapItem<K extends ItemType>(type: K, r: Row): ItemMap[K] {
  const id = r.id as number;
  switch (type) {
    case "launch":
      return {
        id,
        name: r.name,
        targetTime: r.target_time,
        targetTimePrecision: r.target_time_precision,
        status: r.status,
        padId: r.pad_id,
        sourceId: r.source_id,
      } as ItemMap[K];
    case "pad":
      return { id, name: r.name, latitude: r.latitude, longitude: r.longitude, sourceId: r.source_id } as ItemMap[K];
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

/** The live Launch for a source identifier: the latest Launch sharing it. */
export async function liveLaunchForSource(db: D1Database, sourceId: string): Promise<Stored<Launch> | null> {
  const row = await db
    .prepare("SELECT id FROM launch WHERE source_id = ? ORDER BY id DESC LIMIT 1")
    .bind(sourceId)
    .first<{ id: number }>();
  return row ? getItem(db, "launch", row.id, { includeUnverified: true }) : null;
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
}

/** Attachments of a subject. Hidden when the attachment or its item is Unverified, unless requested. */
export async function listAttachments(
  db: D1Database,
  subject: Subject,
  options: ReadOptions = {},
): Promise<StoredAttachment[]> {
  const { results } = await db
    .prepare(
      `SELECT t.id, t.item_type, t.item_id, ${PROV_COLUMNS} FROM attachment t ${provJoins("t")}
       WHERE t.subject_type = ? AND t.subject_id = ? ORDER BY t.id`,
    )
    .bind(subject.type, subject.id)
    .all<Row & { item_type: "stream" | "reference"; item_id: number }>();
  const out: StoredAttachment[] = [];
  for (const r of results) {
    if (r.p_class === "Unverified" && !options.includeUnverified) continue;
    const item = await getItem(db, r.item_type, r.item_id, options);
    if (!item) continue;
    out.push({
      id: r.id as number,
      subject,
      item: { type: r.item_type, id: r.item_id, item: item.item },
      provenance: await toProvenance(db, r),
      entityId: r.p_entity_id,
    });
  }
  return out;
}

/** Inferred facts about a subject, with their Provenance. */
export async function listFacts(db: D1Database, subject: Subject, options: ReadOptions = {}): Promise<Stored<Fact>[]> {
  const { results } = await db
    .prepare(
      `SELECT t.id, t.key, t.value, ${PROV_COLUMNS} FROM fact t ${provJoins("t")}
       WHERE t.subject_type = ? AND t.subject_id = ? ORDER BY t.id`,
    )
    .bind(subject.type, subject.id)
    .all<Row & { key: string; value: string }>();
  const out: Stored<Fact>[] = [];
  for (const r of results) {
    if (r.p_class === "Unverified" && !options.includeUnverified) continue;
    out.push({
      item: { id: r.id as number, subject, key: r.key, value: r.value },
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
