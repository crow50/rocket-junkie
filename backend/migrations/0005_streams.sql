-- Streams from Launch Library 2 (issue #7, ADR-0006).

-- Which detailed lookups a Launch is owed. The poller's own bookkeeping, so not provenance.
--   target_time: the hour-or-better target time lookups follow; NULL while it is coarser
--   target_since: when we first saw that target time
--   first_done: the lookup made when the target time was first known to the hour has happened
--   early_done, late_done: the lookups before liftoff made for this target time; reset when it moves
CREATE TABLE stream_lookup (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id) ON DELETE CASCADE,
  target_time TEXT,
  target_since TEXT,
  first_done INTEGER NOT NULL DEFAULT 0 CHECK (first_done IN (0, 1)),
  early_done INTEGER NOT NULL DEFAULT 0 CHECK (early_done IN (0, 1)),
  late_done INTEGER NOT NULL DEFAULT 0 CHECK (late_done IN (0, 1))
);
