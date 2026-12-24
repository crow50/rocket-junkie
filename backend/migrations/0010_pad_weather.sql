-- Issue #16: forecast sky cover at each Launch's pad, fetched and kept by the Worker so a phone sends
-- nothing about its user. One row per pad: the source, when it was fetched, when it expires (the
-- source's own Expires, within limits), and the hourly sky cover as JSON [[epochSeconds, percent], ...].
-- The read API answers with the value nearest each Launch's Target time, never the whole series.
CREATE TABLE pad_weather (
  pad_id INTEGER PRIMARY KEY REFERENCES pad (id),
  source TEXT NOT NULL,
  source_url TEXT NOT NULL,
  retrieved_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  series TEXT NOT NULL
);

-- What the read API reads, so a new forecast makes the stored copies out of date (migration 0007).
CREATE TRIGGER read_state_pad_weather_insert AFTER INSERT ON pad_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_pad_weather_update AFTER UPDATE ON pad_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_pad_weather_delete AFTER DELETE ON pad_weather BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
