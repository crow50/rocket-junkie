-- A "stream live" push waits for the Streams (issue #19). LL2 turns a Launch's `webcast_live` on in an
-- ordinary poll, but the Streams themselves only arrive with the detailed lookup that follows, a minute or
-- two later. A push sent in between made the phone read the Launch while its Streams were still the
-- previous try's (not live), find nothing to announce and drop it; no second push ever followed.
--
-- 1 from the moment `webcast_live` turns on until a detailed lookup has stored a Stream LL2 says is live
-- and the push has been queued; 0 otherwise (and cleared when the webcast ends). The poller's own
-- bookkeeping, like the rest of this table, so not provenance.
ALTER TABLE stream_lookup ADD COLUMN live_push_owed INTEGER NOT NULL DEFAULT 0 CHECK (live_push_owed IN (0, 1));
