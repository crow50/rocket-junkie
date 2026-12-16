-- Issue #59: a stored copy of what the read API answers, and one row that says whether it is current.
--
-- `read_state.version` goes up whenever anything the read API reads is written, by the triggers
-- below, so no write path can forget to say so and a write that changes nothing in those tables (a poll
-- that finds LL2 unchanged) leaves it alone. `read_state.data_as_of` follows the poller's freshness
-- timestamps in `poll_state` (the later of the last successful incremental poll and sweep).
-- `read_cache` holds the body built at a version, so a read is one row, not a rebuild.

CREATE TABLE read_state (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  version INTEGER NOT NULL,
  data_as_of TEXT
);
INSERT INTO read_state (id, version, data_as_of)
  VALUES (1, 0, (SELECT MAX(value) FROM poll_state WHERE key IN ('last_incremental_at', 'last_sweep_at')));

-- `route` is the route a body answers, with the Launch id for a Launch's page. `config` is what the
-- body was built under besides the data (the deploy and the Stream ranking settings), so another
-- deploy never serves a copy built under the old ones.
CREATE TABLE read_cache (
  route TEXT PRIMARY KEY,
  version INTEGER NOT NULL,
  config TEXT NOT NULL,
  payload TEXT NOT NULL
) WITHOUT ROWID; -- one write per fill: D1 counts a separate primary-key index as a second row written

CREATE TRIGGER read_state_pad_insert AFTER INSERT ON pad BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_pad_update AFTER UPDATE ON pad BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_pad_delete AFTER DELETE ON pad BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_insert AFTER INSERT ON launch BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_update AFTER UPDATE ON launch BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_delete AFTER DELETE ON launch BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_previous_insert AFTER INSERT ON launch_previous BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_previous_update AFTER UPDATE ON launch_previous BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_previous_delete AFTER DELETE ON launch_previous BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_stream_insert AFTER INSERT ON stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_stream_update AFTER UPDATE ON stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_stream_delete AFTER DELETE ON stream BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_reference_insert AFTER INSERT ON reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_reference_update AFTER UPDATE ON reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_reference_delete AFTER DELETE ON reference BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_insert AFTER INSERT ON attachment BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_update AFTER UPDATE ON attachment BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_delete AFTER DELETE ON attachment BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_field_insert AFTER INSERT ON attachment_field BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_field_update AFTER UPDATE ON attachment_field BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_attachment_field_delete AFTER DELETE ON attachment_field BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_fact_insert AFTER INSERT ON fact BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_fact_update AFTER UPDATE ON fact BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_fact_delete AFTER DELETE ON fact BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_agent_insert AFTER INSERT ON prov_agent BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_agent_update AFTER UPDATE ON prov_agent BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_agent_delete AFTER DELETE ON prov_agent BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_activity_insert AFTER INSERT ON prov_activity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_activity_update AFTER UPDATE ON prov_activity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_activity_delete AFTER DELETE ON prov_activity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_entity_insert AFTER INSERT ON prov_entity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_entity_update AFTER UPDATE ON prov_entity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_entity_delete AFTER DELETE ON prov_entity BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_derivation_insert AFTER INSERT ON prov_derivation BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_derivation_update AFTER UPDATE ON prov_derivation BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_prov_derivation_delete AFTER DELETE ON prov_derivation BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_poll_state_insert AFTER INSERT ON launch_poll_state BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_poll_state_update AFTER UPDATE OF upcoming ON launch_poll_state BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_launch_poll_state_delete AFTER DELETE ON launch_poll_state BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_data_as_of_insert AFTER INSERT ON poll_state
WHEN NEW.key IN ('last_incremental_at', 'last_sweep_at')
BEGIN UPDATE read_state SET data_as_of = (SELECT MAX(value) FROM poll_state WHERE key IN ('last_incremental_at', 'last_sweep_at')) WHERE id = 1; END;
CREATE TRIGGER read_state_data_as_of_update AFTER UPDATE ON poll_state
WHEN NEW.key IN ('last_incremental_at', 'last_sweep_at')
BEGIN UPDATE read_state SET data_as_of = (SELECT MAX(value) FROM poll_state WHERE key IN ('last_incremental_at', 'last_sweep_at')) WHERE id = 1; END;
CREATE TRIGGER read_state_data_as_of_delete AFTER DELETE ON poll_state
WHEN OLD.key IN ('last_incremental_at', 'last_sweep_at')
BEGIN UPDATE read_state SET data_as_of = (SELECT MAX(value) FROM poll_state WHERE key IN ('last_incremental_at', 'last_sweep_at')) WHERE id = 1; END;
