-- Streams from Launch Library 2 (issue #7, ADR-0006).

-- Which detailed lookups a Launch is owed. The poller's own bookkeeping, so not provenance.
--   target_time: the hour-or-better target time lookups follow; NULL while it is coarser
--   target_since: when we first saw that target time
--   first_done: the lookup made when the target time was first known to the hour has happened
CREATE TABLE stream_lookup (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id) ON DELETE CASCADE,
  target_time TEXT,
  target_since TEXT,
  first_done INTEGER NOT NULL DEFAULT 0 CHECK (first_done IN (0, 1))
);

-- A milestone lookup already made. Keyed by the target time, so each happens once per value.
CREATE TABLE stream_milestone (
  launch_id INTEGER NOT NULL REFERENCES launch (id) ON DELETE CASCADE,
  target_time TEXT NOT NULL,
  milestone TEXT NOT NULL CHECK (milestone IN ('early', 'late')),
  PRIMARY KEY (launch_id, target_time, milestone)
);
