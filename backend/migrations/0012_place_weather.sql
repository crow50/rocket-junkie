-- Issue #16, landing sites: a forecast belongs to a place (coordinates rounded to about a kilometre, src/weather/place.ts), not to a
-- pad, so a pad and a landing zone that are the same place share one row and one fetch. Replaces pad_weather, which was only a
-- cache of what the weather services say and is fetched again within minutes, so nothing is copied over.
DROP TABLE pad_weather;

CREATE TABLE place_weather (
  place TEXT PRIMARY KEY,
  latitude REAL NOT NULL,
  longitude REAL NOT NULL,
  source TEXT NOT NULL,
  source_url TEXT NOT NULL,
  retrieved_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  series TEXT NOT NULL
);

-- What the read API reads, so a new forecast makes the stored copies out of date (migration 0007).
CREATE TRIGGER read_state_place_weather_insert AFTER INSERT ON place_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_place_weather_update AFTER UPDATE ON place_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_place_weather_delete AFTER DELETE ON place_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
