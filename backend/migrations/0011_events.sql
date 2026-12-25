-- Issue #28 (ADR-0011): Events from Launch Library 2, in tables of their own with provenance inline. Purely
-- additive. An Event is always Asserted, by Launch Library 2: `retrieved_at` is when the stored facts were
-- last retrieved (it moves only when they change), `source_url` is the response they came from.
CREATE TABLE event (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  source_id TEXT NOT NULL UNIQUE,        -- LL2's event id
  name TEXT NOT NULL,
  type_id TEXT,
  type_name TEXT,                        -- as LL2 gives it; the listing group is worked out when read
  date TEXT,
  date_precision TEXT,                   -- as LL2 gives it (ADR-0005)
  duration_seconds INTEGER,
  location TEXT,
  description TEXT,
  webcast_live INTEGER,                  -- 0, 1 or NULL when not said
  last_updated TEXT,
  in_window INTEGER NOT NULL DEFAULT 1 CHECK (in_window IN (0, 1)),
  method TEXT NOT NULL,
  retrieved_at TEXT NOT NULL,
  source_url TEXT
);

-- The Launches LL2 says an Event is about, by LL2's Launch id; they resolve to Launches we hold when read.
CREATE TABLE event_launch (
  event_id INTEGER NOT NULL REFERENCES event (id),
  launch_source_id TEXT NOT NULL,
  PRIMARY KEY (event_id, launch_source_id)
) WITHOUT ROWID;

CREATE TABLE event_stream (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  event_id INTEGER NOT NULL REFERENCES event (id),
  url TEXT NOT NULL,
  title TEXT,
  publisher TEXT,
  type_id TEXT,
  type_name TEXT,
  priority INTEGER,
  language TEXT,
  live INTEGER,
  start_time TEXT,
  end_time TEXT,
  hidden_reason TEXT,
  retrieved_at TEXT NOT NULL,
  withdrawn_at TEXT,
  UNIQUE (event_id, url)
);

CREATE TABLE event_reference (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  event_id INTEGER NOT NULL REFERENCES event (id),
  url TEXT NOT NULL,
  title TEXT,
  type_name TEXT,
  retrieved_at TEXT NOT NULL,
  withdrawn_at TEXT,
  UNIQUE (event_id, url)
);

-- What the read API reads, so a change reaches clients (migration 0007).
CREATE TRIGGER read_state_event_insert AFTER INSERT ON event BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_update AFTER UPDATE ON event BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_delete AFTER DELETE ON event BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_launch_insert AFTER INSERT ON event_launch BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_launch_delete AFTER DELETE ON event_launch BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_stream_insert AFTER INSERT ON event_stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_stream_update AFTER UPDATE ON event_stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_stream_delete AFTER DELETE ON event_stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_reference_insert AFTER INSERT ON event_reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_reference_update AFTER UPDATE ON event_reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_event_reference_delete AFTER DELETE ON event_reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
