-- Scrub inference (issue #6, ADR-0003, ADR-0004).
--
-- An inferred fact carries human-readable evidence assembled from what it was derived from, for
-- example "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of ...".
-- Shown in "Why am I seeing this?". NULL for facts with no evidence text.
ALTER TABLE fact ADD COLUMN evidence TEXT;
