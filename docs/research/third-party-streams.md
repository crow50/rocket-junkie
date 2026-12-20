# Finding third-party YouTube launch streams (#8)

Research for [#8](https://github.com/crow50/rocket-junkie/issues/8), done 2026-12-20, so that #9 can attach a candidate Stream to a Launch by a deterministic rule: channel on an allowlist, a time window around the Target time, and the mission name in the title. Nothing here is built.

What was and was not tested:

- **Tested** from the owner's machine: both channels' RSS feeds (fetched once each), the Launch Library 2 (LL2) data captured on 2026-12-19, and Google's published pages (quota table, API Services Terms, Developer Policies, Branding Guidelines, read on 2026-12-20).
- **Not tested:** any call to the YouTube Data API. The `videos.list` parts and fields named below (`liveStreamingDetails`, `liveBroadcastContent`) come from the API reference as the author knows it, not from a page fetched for this note. It needs a key from a Google Cloud project, which the owner has not made. Everything said about it comes from Google's documentation.
- To find the channel ids, three public watch pages were read once by hand. The product must never do that: see [Terms](#terms-and-policy-for-an-ad-supported-app).

## Recommended approach

Two steps, run by the Worker, with no user data and no accounts:

1. **Discover** with each allowlisted channel's RSS feed: `https://www.youtube.com/feeds/videos.xml?channel_id=<id>`. No key, no quota. It returns the channel's 15 newest videos with video id, title, published and updated times, and the description.
2. **Check** the candidates with the Data API, `videos.list` with `part=snippet,liveStreamingDetails`, up to 50 ids per call: `liveBroadcastContent` (upcoming, live or none), `scheduledStartTime`, `actualStartTime` and `actualEndTime`. This is the machine-readable time #9's window needs.

Why not RSS alone: its `published` time is not the stream's start time (see [what the feeds showed](#what-the-feeds-showed)), and it has no live status.
Why not the API alone: `search.list` is capped at 100 calls a day by default and finds only what a query matches. The RSS feed is the cheap way to learn that a new video exists.

If a key is never made, RSS alone still finds the stream and its video id, and #9 would match on the description's stated liftoff time instead of `scheduledStartTime`. That is weaker.

### Quota math

Google's current quota page: the default is **10,000 units a day** for everything except `search.list` and `videos.insert`, which have their own bucket of **100 calls a day** each. `videos.list`, `playlistItems.list` and `channels.list` cost **1 unit** a call; `search.list` costs 1 against its own cap. The day resets at midnight Pacific time.

| Step | Calls | Units a day |
| --- | --- | --- |
| RSS, 2 channels, every 15 minutes (the feeds are served with `max-age=900`) | 192 requests | 0 |
| `videos.list`, one call per RSS poll that shows a new or changed entry, at most every 15 minutes | at most 96 | 96 |
| `videos.list`, every 5 minutes for the last 2 hours before each of 6 launches | 144 | 144 |
| **Total, a busy day** | | **about 240, or 2.4 percent of the default** |

Even with ten times the traffic this stays far inside the default, so no quota-extension audit should be needed. Polling only while a Launch with a known hour is within 48 hours would cut it further.

## Channels

Both are confirmed from their own videos and feeds:

| Channel | Channel id | What it carries |
| --- | --- | --- |
| Spaceflight Now | `UCoLdERT4-TJ82PJOHSrsZLQ` | Full launch broadcasts for SpaceX Falcon 9 and Starship, and also Ariane 6. Daily news shows and timelapses too, so a title match is needed. |
| NASASpaceflight | `UCSUu1lih2RifWkKtDOJdsBA` | Starship above all, plus some Falcon 9 launches, with long previews and recaps. |

Coverage in LL2 over the 12 launches from 2026-12-09 to 2026-12-19 (4 of them SpaceX):

- Spaceflight Now was already listed by LL2 on 4 launches, all SpaceX. NASASpaceflight on 1.
- X was listed on 4. Six of the 12 had no stream at all, and those were Chinese, Russian and Rocket Lab launches.
- LL2 lists these channels often but not always. Spaceflight Now's broadcast of the Ariane 62 Metop-SG B1 launch (liftoff 2026-12-22T00:36Z) was in its feed four days ahead, while LL2's list for that launch has only Arianespace and ESA.
- SpaceX launches far ahead list only X (USSF-494, nine days out), and nearer ones add a SPACE AFFAIRS re-stream. So #9 matters most for a SpaceX launch whose only listed stream is X.

Other channels worth considering later: SPACE AFFAIRS (LL2 lists it as an Unofficial Re-stream) and Arianespace and ESA for Ariane (LL2 already lists both). They are not needed for the first cut.

## What the feeds showed

One fetch of each feed on 2026-12-20, compared with the LL2 data:

- The feed has 15 entries: about five days of Spaceflight Now and six of NASASpaceflight. A busy week could push a stream out.
- Scheduled streams do appear before they go live. NASASpaceflight's Starship Flight 16 stream was published on 12-15 for a launch on 12-20, and Spaceflight Now's was published about 26 hours ahead.
- **`published` is not the start time.** Spaceflight Now's Amazon Leo broadcast shows `published` 11:39Z on 12-19, after the 11:18Z liftoff, while LL2 gives its start as 07:57Z. So the window must come from `scheduledStartTime`, not from the feed.
- **Streams start well before liftoff and by a different amount each time** (by LL2's start times): 30 minutes (USSF-491), 3 hours 20 minutes (Amazon Leo) and 6 hours (NASASpaceflight's Starship). The window around the Target time has to be wide before it and short after it, for example from 8 hours before to 1 hour after, and then the other signals decide.
- **Titles often omit the mission name.** Spaceflight Now's titles are "SpaceX Falcon 9 rocket launches from California on secretive mission for U.S. Space Force" (LL2: USSF-491) and "...launches European weather satellite" (LL2: Metop-SG B1). NASASpaceflight's include it ("SpaceX Launches Falcon 9 with USSF-321").
- **The description is better than the title.** Spaceflight Now's descriptions give the pad and the planned liftoff in UTC ("Space Launch Complex 40 ... 6:18 a.m. EST (1118 UTC)"), and sometimes the mission ("Eumetsat's Metop-SGB1"). The spelling differs from LL2's ("Metop-SG B1"), so a name match must ignore case, spaces and hyphens. That is a documented normalisation and not fuzzy matching.

Suggested signals for #9, to settle there: channel on the allowlist; `scheduledStartTime` or `actualStartTime` inside the window; and at least one of the mission name (normalised), or the pad name, or a UTC liftoff time within a few minutes of the Target time, found in the title or description. Anything that does not match stays Unverified and hidden.

## Terms and policy for an ad-supported app

From the YouTube API Services Terms of Service and Developer Policies, read 2026-12-20. They are Google's words, so read them again before building, and treat this as a summary and not legal advice.

- **Ad-supported apps are allowed.** "Developing ad-enabled API Clients" is a permitted use, and an API client may be sold.
- **Ads and YouTube content.** An app must not "sell advertising ... placed on or within YouTube audiovisual content or the YouTube player" without YouTube's written approval. It must not "sell advertising ... on any page or screen that contains YouTube API Data" unless other content not from YouTube on that page "offers enough independent value" without it. So: no ad on the Launch page or the Watch screen, which is what #21 already says. A list screen with ads should not carry YouTube-derived fields such as titles or live status, to stay clearly on the safe side. The safest design keeps YouTube-derived data off any screen with an ad.
- **Storage.** Data fetched without a user's login (here, all of it) may be stored only temporarily, for **no more than 30 calendar days**, and must then be refreshed or deleted. Stored data should match what YouTube currently says. This conflicts with keeping every earlier version of a record (ADR-0004), so a matched Stream's YouTube-sourced fields (title, times, description) would need a 30-day purge or refresh. Keep the video id and our own Derived Provenance (the rule inputs that matched) apart from YouTube's text.
- **No scraping.** The policies forbid scraping YouTube applications, and forbid using "any technology other than YouTube API Services" to retrieve API Data. The RSS feed is a public syndication feed and is not an API Service, so its data is not API Data, but it is not covered or promised by the API terms either. Reading watch pages is scraping and must not be a product feature.
- **Branding.** Wherever YouTube content is shown, show YouTube's brand features as the Branding Guidelines require, and any logo must link back to YouTube content.
- **Playback.** Do not charge to watch a video in an embedded player, or gate it behind another action. A paid "Remove ads" purchase does not gate playback, so it is fine. Do not play audio or video from a background player that is not on the user's screen.
- **The embed is already an API Service.** Playing a Stream in the app (#13) uses the YouTube player, so the app is already an API Client for these terms, and these rules apply to it.
- **A privacy policy is required**, and it must say that third parties may serve ads. #26 covers this.

## Open risks

- **A channel does not stream a launch**, or the title and description say nothing we can match: the Stream stays hidden, and a SpaceX launch is left with X only. Measure how often on real launches before relying on it.
- **The feed is undocumented.** Google could change or withdraw it, and its 15-entry window can push a stream out on a busy week. The fallback is the uploads playlist through `playlistItems.list` (1 unit), which was not tested here.
- **Two launches close together** on one channel: the window alone cannot tell them apart, so the name, pad or time signal must.
- **Quota or key.** A leaked key could be abused and burn the daily quota. Keep it as a Worker secret, restrict it to the YouTube Data API, and never ship it in the app.
- **The 30-day rule against history** (above) needs a decision when #9 is built.
- **The terms change.** Google revised them in 2026 (the Developer Policies mention a June 1, 2026 change on derived metrics). Read the current text again before launch.
- **Ads near YouTube data.** The independent-value clause is a judgment, so the safe line in this note is the one to follow unless the owner asks for approval from YouTube.

## Decisions for the owner

1. Make a Google Cloud project and a YouTube Data API key, so the check step can be built and tested. Without it, only the weaker RSS-only matching is possible.
2. Accept the 30-day storage limit for YouTube-sourced fields.
3. Approve the allowlist: Spaceflight Now and NASASpaceflight.

No ADR is raised here: the approach is a config-driven allowlist and a matching module, and it can be removed without touching the data model. The 30-day retention against ADR-0004 should get one when #9 is built, if the history rule has to change.

## Sources

All read on 2026-12-20.

- YouTube Data API, quota costs: https://developers.google.com/youtube/v3/determine_quota_cost
- YouTube API Services Terms of Service: https://developers.google.com/youtube/terms/api-services-terms-of-service
- YouTube API Services Developer Policies: https://developers.google.com/youtube/terms/developer-policies
- YouTube API Services Branding Guidelines: https://developers.google.com/youtube/terms/branding-guidelines
- Channel RSS feeds: `https://www.youtube.com/feeds/videos.xml?channel_id=UCoLdERT4-TJ82PJOHSrsZLQ` and `...UCSUu1lih2RifWkKtDOJdsBA`, fetched once each; the real LL2 captures are in `backend/test/fixtures/ll2/captured/` (#97).
