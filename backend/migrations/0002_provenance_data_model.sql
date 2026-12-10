-- Provenance-aware data model (ADR-0003, refined by ADR-0004).
--
-- PROV mapping:
--   prov_entity     = PROV Entity   (anything we store and may explain: an item, an attachment,
--                                    an inferred fact, a Launch's link to its previous Launch)
--   prov_activity   = PROV Activity (one retrieval or rule run: method, retrieved_at, source_url)
--   prov_agent      = PROV Agent    (the source that asserted, or the rule+version that derived)
--   prov_derivation = PROV wasDerivedFrom (a Derived entity -> the entities it came from)
-- Item tables hold the facts; each item row points at its prov_entity.
-- Only the domain module writes (src/domain.ts); it enforces what SQLite cannot.

CREATE TABLE prov_agent (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  kind TEXT NOT NULL CHECK (kind IN ('source', 'rule')),
  name TEXT NOT NULL,
  version TEXT NOT NULL DEFAULT '',          -- rule version; '' for sources
  UNIQUE (kind, name, version)
);

CREATE TABLE prov_activity (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  agent_id INTEGER NOT NULL REFERENCES prov_agent (id),
  method TEXT NOT NULL,
  retrieved_at TEXT NOT NULL,
  source_url TEXT
);

CREATE TABLE prov_entity (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  kind TEXT NOT NULL CHECK (kind IN
    ('launch', 'pad', 'stream', 'reference', 'attachment', 'previous_launch', 'fact')),
  class TEXT NOT NULL CHECK (class IN ('Asserted', 'Derived', 'Unverified')),
  activity_id INTEGER NOT NULL REFERENCES prov_activity (id)
);

CREATE TABLE prov_derivation (
  entity_id INTEGER NOT NULL REFERENCES prov_entity (id),
  source_entity_id INTEGER NOT NULL REFERENCES prov_entity (id),
  PRIMARY KEY (entity_id, source_entity_id)
);

CREATE TABLE pad (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  name TEXT NOT NULL,
  latitude REAL,
  longitude REAL,
  source_id TEXT
);

-- One row per try. source_id is the source's own identifier and is NOT unique: after a scrub
-- the scrubbed Launch is frozen and a new Launch (higher id) shares it; the highest id is live.
-- Status and target_time_precision are stored exactly as the source gives them (ADR-0005).
CREATE TABLE launch (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  name TEXT NOT NULL,
  target_time TEXT,
  target_time_precision TEXT,
  status TEXT,
  pad_id INTEGER REFERENCES pad (id),
  source_id TEXT
);
CREATE INDEX launch_source_id ON launch (source_id);

-- A Launch's link to its previous try, with its own Provenance. At most one per Launch.
CREATE TABLE launch_previous (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id),
  previous_launch_id INTEGER NOT NULL REFERENCES launch (id),
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id)
);

-- Earlier values of the only two fields that keep history. The current value lives on launch;
-- a row here is a value that was replaced, with the Provenance it had.
CREATE TABLE launch_history (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  launch_id INTEGER NOT NULL REFERENCES launch (id),
  field TEXT NOT NULL CHECK (field IN ('target_time', 'status')),
  value TEXT,
  precision TEXT,                            -- only for target_time
  activity_id INTEGER NOT NULL REFERENCES prov_activity (id)
);

CREATE TABLE stream (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  url TEXT NOT NULL,
  title TEXT
);

CREATE TABLE reference (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  url TEXT NOT NULL,
  title TEXT
);

-- A Stream or Reference attached to a subject. The (subject_type, subject_id) and
-- (item_type, item_id) pairs cannot be foreign keys; the domain module checks them.
-- subject_type is 'launch' only in v1 so Events can be added later without reshaping Streams.
CREATE TABLE attachment (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  subject_type TEXT NOT NULL CHECK (subject_type IN ('launch')),
  subject_id INTEGER NOT NULL,
  item_type TEXT NOT NULL CHECK (item_type IN ('stream', 'reference')),
  item_id INTEGER NOT NULL
);
CREATE INDEX attachment_subject ON attachment (subject_type, subject_id);

-- An inferred fact about a subject, e.g. ("launch", 7, "status", "Scrubbed"). Always Derived.
CREATE TABLE fact (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_id INTEGER NOT NULL UNIQUE REFERENCES prov_entity (id),
  subject_type TEXT NOT NULL CHECK (subject_type IN ('launch')),
  subject_id INTEGER NOT NULL,
  key TEXT NOT NULL,
  value TEXT NOT NULL
);
CREATE INDEX fact_subject ON fact (subject_type, subject_id);
