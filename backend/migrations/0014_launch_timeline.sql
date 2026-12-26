-- A Launch's planned timeline (issue #107): the steps Launch Library 2 lists from before liftoff to after it, as it gives them in a
-- `detailed` response. The steps are one JSON value (`[{ offsetSeconds, name, description }]`, in LL2's order, the offset negative before
-- liftoff), written at most once per lookup and only when it changed. Its Provenance is the retrieval that last wrote it (`activity_id`,
-- as `launch_rocket_detail` does, ADR-0008); the source is always Launch Library 2, so the class is always Asserted. `dropped` counts the
-- steps of that lookup whose time or name could not be read. No row means no detailed lookup has shown a timeline; an empty list is LL2
-- saying it lists none. A lighter response does not retract a stored timeline (ADR-0004).
CREATE TABLE launch_timeline (
  launch_id INTEGER PRIMARY KEY REFERENCES launch (id),
  steps TEXT NOT NULL,
  dropped INTEGER NOT NULL DEFAULT 0,
  activity_id INTEGER NOT NULL REFERENCES prov_activity (id)
);

-- The read API serves this table, so a change to it raises the read version (migration 0007, ADR-0007).
CREATE TRIGGER read_state_launch_timeline_insert AFTER INSERT ON launch_timeline BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_timeline_update AFTER UPDATE ON launch_timeline BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_timeline_delete AFTER DELETE ON launch_timeline BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
