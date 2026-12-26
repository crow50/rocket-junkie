-- Issue #31 (ADR-0012): pictures from NASA's image and video library for the Launches and Events NASA is involved
-- in. Purely additive. We store metadata only (never the files): the library's id, title, date, credit and the
-- addresses of two sizes. A picture is attached to a Launch or an Event by a rule (src/imagery/match.ts), so its
-- Provenance is always Derived and is kept in the match row, inline (the same choice as ADR-0011, since an Event
-- cannot be named by prov_entity).
CREATE TABLE nasa_image (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  nasa_id TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  date TEXT NOT NULL,              -- the library's date_created, ISO 8601 UTC
  photographer TEXT NOT NULL,      -- as the library gives it; always starts with "NASA" (the credit rule)
  center TEXT,
  thumbnail_url TEXT NOT NULL,
  image_url TEXT NOT NULL,
  width INTEGER,                   -- of image_url, when the library says
  height INTEGER,
  library_url TEXT NOT NULL,
  retrieved_at TEXT NOT NULL       -- moves only when the stored facts change
);

-- Which picture matched which Launch (its row, one try) or Event, and the rule's inputs that matched.
CREATE TABLE image_match (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  subject_type TEXT NOT NULL CHECK (subject_type IN ('launch', 'event')),
  subject_id INTEGER NOT NULL,
  image_id INTEGER NOT NULL REFERENCES nasa_image (id),
  rule_version TEXT NOT NULL,
  keyword TEXT NOT NULL,           -- the library keyword that equalled the name
  name TEXT NOT NULL,              -- the name (or form of it) it equalled
  name_form TEXT NOT NULL,         -- which form of which name (see match.ts)
  window_start TEXT NOT NULL,
  window_end TEXT NOT NULL,
  anchor TEXT NOT NULL,            -- the Launch's Target time or the Event's date the window was taken around
  credit TEXT NOT NULL,            -- the credit that satisfied the rule
  retrieved_at TEXT NOT NULL,
  source_url TEXT NOT NULL,        -- the library search that returned it
  UNIQUE (subject_type, subject_id, image_id)
);
CREATE INDEX image_match_subject ON image_match (subject_type, subject_id);

-- When each Launch or Event was last searched, so a search is repeated on a schedule and not on every tick.
CREATE TABLE image_fetch (
  subject_type TEXT NOT NULL CHECK (subject_type IN ('launch', 'event')),
  subject_id INTEGER NOT NULL,
  fetched_at TEXT NOT NULL,
  PRIMARY KEY (subject_type, subject_id)
) WITHOUT ROWID;

-- What the read API reads, so a change reaches clients (migration 0007).
CREATE TRIGGER read_state_nasa_image_insert AFTER INSERT ON nasa_image BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_nasa_image_update AFTER UPDATE ON nasa_image BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_nasa_image_delete AFTER DELETE ON nasa_image BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_image_match_insert AFTER INSERT ON image_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_image_match_update AFTER UPDATE ON image_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_image_match_delete AFTER DELETE ON image_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
