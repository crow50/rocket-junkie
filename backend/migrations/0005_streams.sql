-- Streams from Launch Library 2 (issue #7, ADR-0006).

-- A Stream's fields as LL2 gives them, holding only their latest value (ADR-0004). Images are not
-- stored (#30). `live` is LL2's flag (1 or 0), trusted only while the Launch's webcast_live is 1.
ALTER TABLE stream ADD COLUMN publisher TEXT;
ALTER TABLE stream ADD COLUMN type_id TEXT;
ALTER TABLE stream ADD COLUMN type_name TEXT;
ALTER TABLE stream ADD COLUMN priority INTEGER;
ALTER TABLE stream ADD COLUMN language TEXT;
ALTER TABLE stream ADD COLUMN live INTEGER;
ALTER TABLE stream ADD COLUMN start_time TEXT;
ALTER TABLE stream ADD COLUMN end_time TEXT;
-- Ours, not the source's: why the Stream is hidden by default, or NULL if it is not.
ALTER TABLE stream ADD COLUMN hidden_reason TEXT;
-- When LL2's stream list stopped including it: kept for history, never served. NULL while listed.
ALTER TABLE stream ADD COLUMN withdrawn_at TEXT;

-- Launch fields this adds to the Launch-and-Pad normalizer: whether LL2 says the webcast is on
-- (1 or 0; NULL if never stated). A stored Stream counts as live only while this is 1.
ALTER TABLE launch ADD COLUMN webcast_live INTEGER;

-- Which detailed lookups a Launch is owed. The poller's own bookkeeping, so not provenance.
--   target_time: the hour-or-better target time lookups follow; NULL while it is coarser
--   target_since: when we first saw that target time
--   first_done: the lookup made when the target time was first known to the hour has happened
--   early_done, late_done: the lookups before liftoff made for this target time; reset when it moves
--   webcast_live, ended: as last observed, to notice webcast_live changing and an outcome arriving
--   event_pending: one of those happened and its lookup has not been made
CREATE TABLE stream_lookup (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id) ON DELETE CASCADE,
  target_time TEXT,
  target_since TEXT,
  first_done INTEGER NOT NULL DEFAULT 0 CHECK (first_done IN (0, 1)),
  early_done INTEGER NOT NULL DEFAULT 0 CHECK (early_done IN (0, 1)),
  late_done INTEGER NOT NULL DEFAULT 0 CHECK (late_done IN (0, 1)),
  webcast_live INTEGER NOT NULL DEFAULT 0 CHECK (webcast_live IN (0, 1)),
  ended INTEGER NOT NULL DEFAULT 0 CHECK (ended IN (0, 1)),
  event_pending INTEGER NOT NULL DEFAULT 0 CHECK (event_pending IN (0, 1))
);
