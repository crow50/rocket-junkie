-- Issue #9 (ADR-0013): third-party YouTube broadcasts matched to Launches as Derived Streams. Purely additive.
--
-- `yt_video` is the job's own working record of a video seen on an allowlisted channel's feed. The Stream itself, once matched, is an
-- ordinary `stream` row attached to the Launch with Derived Provenance (ADR-0003), like any other.
--
-- What was fetched from YouTube (title, description, live state, times) is kept only while it is needed and for at most 30 calendar
-- days after `fetched_at` (the YouTube API terms), then cleared, here and on the Stream. A candidate that did not match keeps only
-- its video id, its channel and the reason, and is deleted within 30 days. What stays for good is ours: the video id, the URL, the
-- channel and the matched-signal record in `yt_match`.
CREATE TABLE yt_video (
  video_id TEXT PRIMARY KEY,
  channel_id TEXT NOT NULL,
  first_seen_at TEXT NOT NULL,
  feed_updated TEXT NOT NULL,         -- the feed's own `updated`: an entry that changes is checked again
  needs_check INTEGER NOT NULL DEFAULT 1 CHECK (needs_check IN (0, 1)),
  checked_at TEXT,
  state TEXT NOT NULL DEFAULT 'candidate' CHECK (state IN ('candidate', 'matched', 'unmatched')),
  reason TEXT,                        -- why it is unmatched (our own words)
  -- Fetched from the YouTube Data API:
  fetched_at TEXT,
  title TEXT,
  description TEXT,
  live_state TEXT,
  scheduled_start TEXT,
  actual_start TEXT,
  actual_end TEXT,
  -- Ours:
  launch_id INTEGER REFERENCES launch (id),
  stream_id INTEGER REFERENCES stream (id),
  attachment_id INTEGER REFERENCES attachment (id)
);
CREATE INDEX yt_video_state ON yt_video (state, needs_check);

-- The inputs of the rule that matched an attachment (src/youtube/match.ts), in our own terms, which the API puts in the Stream's
-- Provenance. One row for each Derived attachment.
CREATE TABLE yt_match (
  attachment_id INTEGER PRIMARY KEY REFERENCES attachment (id),
  video_id TEXT NOT NULL,
  inputs TEXT NOT NULL
);

-- What the read API reads, so a change reaches clients (migration 0007).
CREATE TRIGGER read_state_yt_match_insert AFTER INSERT ON yt_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_yt_match_update AFTER UPDATE ON yt_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
CREATE TRIGGER read_state_yt_match_delete AFTER DELETE ON yt_match BEGIN UPDATE read_state SET version = version + 1 WHERE id = 1; END;
