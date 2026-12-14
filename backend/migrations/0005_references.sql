-- References asserted by Launch Library 2 (issue #10, ADR-0003, ADR-0004, ADR-0006).
--
-- A Reference is typed (an official page, a Wikipedia article, or a map) and records what it is
-- about, with that thing's name where known. All three are NULL for References recorded before
-- this migration or by a source that does not say.
ALTER TABLE reference ADD COLUMN kind TEXT CHECK (kind IN ('official', 'wikipedia', 'map'));
ALTER TABLE reference ADD COLUMN about TEXT CHECK (about IN ('launch', 'rocket', 'agency', 'pad', 'program'));
ALTER TABLE reference ADD COLUMN about_name TEXT;

-- Every field of its source's record that an attached item was seen in, such as "pad.wiki_url".
-- Part of the attachment's Provenance, shown in "Why am I seeing this?".
CREATE TABLE attachment_field (
  attachment_id INTEGER NOT NULL REFERENCES attachment (id),
  field TEXT NOT NULL,
  PRIMARY KEY (attachment_id, field)
);

-- An attachment its source no longer lists is withdrawn: kept for history, hidden from reads. This
-- names the retrieval that showed it gone.
ALTER TABLE attachment ADD COLUMN withdrawn_activity_id INTEGER REFERENCES prov_activity (id);
