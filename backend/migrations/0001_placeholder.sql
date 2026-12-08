-- Placeholder so the D1 migration mechanism is exercised end to end.
-- The real data model (Launch, Stream, Reference, Provenance) supersedes this.
CREATE TABLE schema_info (
  id INTEGER PRIMARY KEY,
  note TEXT NOT NULL
);
