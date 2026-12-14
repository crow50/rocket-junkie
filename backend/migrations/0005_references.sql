-- References asserted by Launch Library 2 (issue #10, ADR-0003, ADR-0004).
--
-- A Reference is typed: an official page, a Wikipedia article, or a map (of a Pad). NULL for
-- References recorded before this migration or by a source that does not say.
ALTER TABLE reference ADD COLUMN kind TEXT CHECK (kind IN ('official', 'wikipedia', 'map'));

-- The source's own field an assertion came from, such as "pad.wiki_url", for assertions that come
-- from one field of a larger record. NULL otherwise. Shown in "Why am I seeing this?".
ALTER TABLE prov_activity ADD COLUMN source_field TEXT;
