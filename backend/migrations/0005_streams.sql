-- Streams from Launch Library 2 (issue #7, ADR-0006).

-- Which detailed lookups a Launch is owed. The poller's own bookkeeping, so not provenance.
--   target_time: the hour-or-better target time lookups follow; NULL while it is coarser
--   first_done: the lookup made when the target time was first known to the hour has happened
CREATE TABLE stream_lookup (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id) ON DELETE CASCADE,
  target_time TEXT,
  first_done INTEGER NOT NULL DEFAULT 0 CHECK (first_done IN (0, 1))
);
