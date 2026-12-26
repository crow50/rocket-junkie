# Data fetched from YouTube is kept at most 30 days; matched Streams keep only our own record

#9 attaches third-party YouTube broadcasts (Spaceflight Now, NASASpaceflight) to Launches as Derived Streams, so a SpaceX launch stays watchable when LL2 lists only X.
The research ([docs/research/third-party-streams.md](../research/third-party-streams.md)) read the YouTube API Services Terms and Developer Policies: data fetched without
a user's login, which is all of it here, may be stored only temporarily, for no more than 30 calendar days, and must then be refreshed or deleted. ADR-0004 keeps earlier
versions of records, and that note said the 30-day rule would need a decision when #9 was built.

**Decision.** Everything fetched from YouTube (a video's title, description, live state and times) is kept in the Worker and on the Stream only while it is needed and at
most 30 days after it was last fetched (`YOUTUBE_RETENTION_DAYS` can only lower it):
- While a matched video's Launch is within 2 hours of liftoff and the stream has not ended, it is checked again every 5 minutes, which refreshes those fields.
- After 30 days from the last fetch they are cleared, on `yt_video` and on the Stream (`title`, `start_time`, `end_time`, `live` become null).
- A video that does not match is not kept as text at all: only its id, its channel and the reason (`outside-window`, `no-name-signal`, `ambiguous`, `listed-by-ll2`, ...) stay, and
  the row is deleted within 30 days.
- What stays for good is ours: the video id, the URL, the channel, and the record of what matched (`yt_match`: the channel, the start time and window, which signal and which
  form of the Launch's name). That record uses our own terms and no YouTube text.
- These fields are never written to a history: Stream rows hold only their latest value (ADR-0006), and `yt_video` is a working table, not a history. This is the one exception to
  ADR-0004's "keep earlier versions" for Streams, and only for data from YouTube.

**Where it may be shown.** YouTube bars ads on a screen that carries YouTube API data unless other content gives the screen independent value, and #21 puts an ad in the list. So until
the owner decides, a Stream matched from YouTube is on a Launch's own page and the Watch screen only: `GET /launches` leaves it out (`YOUTUBE_STREAMS_IN_LIST`, off by default). No
ad is on the Launch page or the Watch screen.

**Other rules** (the issue's): the allowlist is configuration; discovery by each channel's public RSS feed (every 15 minutes at most, while a Launch with an hour-or-better Target time is within
48 hours), then `videos.list` (1 unit a call, up to 50 ids) and never `search.list`; a daily units budget (2,000 by default, against the 10,000 quota); nothing is fetched or matched without the
`YOUTUBE_API_KEY` secret (a Preview has no secrets, so it never calls YouTube); a failed call (403, quotaExceeded, 5xx, network) stops that run's checks, changes nothing stored and is retried
later with a growing delay.

## Consequences

- A Stream we matched can lose its title and times 30 days later and still be served, with its Provenance. The app shows it as an untitled third-party Stream.
- A video that appears on a feed only after the Launch's window is not matched; the feed is read only while a Launch is near.
- The rule can miss a real broadcast (the title and description name nothing we can equal, and no liftoff time is stated). It then stays unmatched and hidden, which is the intended failure.
- Migration 0013 is additive (`yt_video`, `yt_match` and read-version triggers on `yt_match`).
