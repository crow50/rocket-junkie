-- A Launch's rocket (issue #60, ADR-0008): its configuration and its boosters' reuse and landings, as
-- Launch Library 2 gives them in a `detailed` response. Each part is one JSON value, written at most
-- once per lookup and only when it changed. Its Provenance is the retrieval that last wrote it
-- (`activity_id`, as `launch_history` does); the source is always Launch Library 2, so the class is
-- always Asserted. A NULL part has never been seen: a lighter response does not retract one (ADR-0004).
CREATE TABLE launch_rocket_detail (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id),
  vehicle TEXT,
  boosters TEXT,
  activity_id INTEGER NOT NULL REFERENCES prov_activity (id)
);

-- The read API serves this table, so a change to it raises the read version (migration 0007, ADR-0007).
CREATE TRIGGER read_state_launch_rocket_detail_insert AFTER INSERT ON launch_rocket_detail BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_rocket_detail_update AFTER UPDATE ON launch_rocket_detail BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_rocket_detail_delete AFTER DELETE ON launch_rocket_detail BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
