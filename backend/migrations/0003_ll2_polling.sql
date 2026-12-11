-- Polling Launch Library 2 (issue #4, ADR-0005).
--
-- Extra Launch fields the Launch-and-Pad normalizer stores. They are plain fields a source states,
-- so they inherit the Launch's own assertion (ADR-0004) and keep only their latest value.
-- Status is stored as given: `status` holds LL2's name (and keeps history, ADR-0004); its LL2 id
-- and abbreviation are kept alongside. Unseen values pass through unchanged.
ALTER TABLE launch ADD COLUMN status_source_id TEXT;
ALTER TABLE launch ADD COLUMN status_abbrev TEXT;
ALTER TABLE launch ADD COLUMN window_start TEXT;
ALTER TABLE launch ADD COLUMN window_end TEXT;
ALTER TABLE launch ADD COLUMN rocket_name TEXT;
ALTER TABLE launch ADD COLUMN agency_name TEXT;
ALTER TABLE launch ADD COLUMN agency_source_id TEXT;
ALTER TABLE launch ADD COLUMN mission_name TEXT;
ALTER TABLE launch ADD COLUMN mission_description TEXT;

CREATE INDEX pad_source_id ON pad (source_id);

-- The poller's own view of each Launch it holds. Not asserted by any source, so not provenance.
--   in_window: target inside the window ahead with precision Month or finer
--   upcoming: still in LL2's upcoming feed as far as we know; 0 once ended or gone
--   lookup_pending: absent from the last complete sweep, awaiting one lookup by id
CREATE TABLE launch_poll_state (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id),
  in_window INTEGER NOT NULL CHECK (in_window IN (0, 1)),
  upcoming INTEGER NOT NULL CHECK (upcoming IN (0, 1)),
  lookup_pending INTEGER NOT NULL DEFAULT 0 CHECK (lookup_pending IN (0, 1))
);

-- Poller bookkeeping: cursor, freshness timestamps, backoff. One row per key.
CREATE TABLE poll_state (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

-- Every call we make to LL2, successful or not, for the sliding 60-minute call budget.
CREATE TABLE poll_call (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  called_at TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('incremental', 'sweep', 'lookup')),
  http_status INTEGER
);
CREATE INDEX poll_call_called_at ON poll_call (called_at);
