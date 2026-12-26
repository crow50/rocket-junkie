# Rocket Junkie backend

A Cloudflare Worker with a D1 database, per
[ADR-0002](../docs/adr/0002-single-poller-backend-phone-side-alerts.md). It is the only
component that talks to Launch Library 2. Terms follow [`CONTEXT.md`](../CONTEXT.md).

It serves the read API for upcoming Launches, and a scheduled poller keeps Launches, Pads and
their Streams and References current (see [Polling Launch Library 2](#polling-launch-library-2)):

| Route               | Response                                                        |
| ------------------- | --------------------------------------------------------------- |
| `GET /launches`     | The upcoming Launches, with `dataAsOf` (see [the read API](../docs/api.md)) |
| `GET /launches/:id` | One Launch, with `dataAsOf` (see [the read API](../docs/api.md)) |
| `GET /health`       | `200` with `{"version": "<git sha>"}`, or `dev` locally         |

The read API's contract, with examples, is in [`docs/api.md`](../docs/api.md). A test
(`test/api-contract.test.ts`) checks every example in it against the Worker, so change the
document whenever the contract changes.

Every route is https only, rate limited per client (60 requests a minute), refuses
unexpected methods and query parameters, sends no CORS headers and logs no personal data.
See the [security baseline](../docs/security.md) for the threat checklist and the logging
and abuse policy.

## Develop and test (no Cloudflare account needed)

Requires Node 22.23.5 (see `.nvmrc`).

```bash
cd backend
npm ci
npm run typecheck
npm test
```

Tests run inside the Workers runtime against a local in-memory D1. Before each test file,
every file in `migrations/` is applied with Cloudflare's own migration mechanism.

```bash
npx wrangler d1 migrations apply DB --local   # apply migrations to the local dev database
npm run dev                                    # run the Worker locally at https://localhost:8787
```

Add a migration with `npx wrangler d1 migrations create DB <name>`. If you change
`wrangler.jsonc`, run `npm run cf-typegen` and commit the updated `worker-configuration.d.ts`.

## One-time human setup

These steps need the owner's Cloudflare account. They are tracked in
[#25 Create accounts and wire up secrets](https://github.com/crow50/rocket-junkie/issues/25).
Nothing in this repository contains an account ID or token. The production `database_id` is in
`wrangler.jsonc`, because Cloudflare's Git builds deploy from that file; on its own it gives no access to
the account.

1. Create a [Cloudflare account](https://dash.cloudflare.com/sign-up).
2. Log in from your machine: `npx wrangler login`.
3. Create the database: `npx wrangler d1 create rocket-junkie`.
4. Copy the `database_id` it prints into `wrangler.jsonc` (done: the owner's database is set there).
   Local dev and tests ignore this value.
5. Apply migrations to the real database: `npx wrangler d1 migrations apply DB --remote`.
6. Deploy, supplying the version (the git commit SHA) at deploy time:

   ```bash
   npx wrangler deploy --var VERSION:$(git rev-parse HEAD)
   ```

   Without `--var VERSION:...`, `/health` reports `dev`.
7. Check it: `curl https://<your-worker>.workers.dev/health`. The owner's Worker also has its own name,
   `https://rocketjunkie.earthtoorbit.space/health` (the `routes` entry in `wrangler.jsonc`; see [docs/cloudflare.md](../docs/cloudflare.md)).
8. In the dashboard, confirm Workers Logs matches `wrangler.jsonc` (invocation logs are on for now, traces off)
   and that no Logpush job exists (see the [security baseline](../docs/security.md)).

### Deploying from Cloudflare's Git integration

When the Worker is connected to this repository in the Cloudflare dashboard, set its build settings
(Settings, Build) to:

| Field | Value |
| --- | --- |
| Root directory | `backend` |
| Build command | `npm ci` |
| Deploy command | `npx wrangler d1 migrations apply DB --remote && npx wrangler deploy --var VERSION:$WORKERS_CI_COMMIT_SHA` |

Without the root directory, Wrangler runs at the repository root, finds no Worker and fails with
"Could not detect a directory containing static files".

For branches (Non-production branch deploy command) use `npx wrangler preview`. A Preview is its own
Worker, so `npx wrangler versions upload` fails there ("The name in your wrangler.jsonc file must match
the name of your Worker"). `npx wrangler preview` reads the `previews` block in `wrangler.jsonc`: the
same non-secret vars, a separate empty D1 database (`rocket-junkie-preview`, migrations applied by hand
with a config that binds only that database) and its own rate-limiter namespace, so a preview never
touches production data. Previews run no cron triggers and hold no secrets. When a var changes, change
it in both places.

CI only runs tests. It does not deploy and needs no secrets.

## Pinned versions

Node, wrangler, Vitest, the Workers Vitest plugin and TypeScript are pinned to exact versions
in `package.json` and `.nvmrc`. The Workers compatibility date is pinned in `wrangler.jsonc`.

## Data model

Migration `0002_provenance_data_model.sql` and `src/domain.ts` implement
[ADR-0003](../docs/adr/0003-provenance-first-data-model.md) as refined by
[ADR-0004](../docs/adr/0004-provenance-on-attachments-and-limited-history.md). Only the domain
module writes; it checks attachment subjects and derivation sources, which the database cannot.

| Table | PROV concept |
| --- | --- |
| `prov_entity` | **Entity**: every stored thing that can be explained (a Launch, Pad, Stream, Reference, attachment, a Launch's previous-Launch link, an inferred fact), with its class `Asserted` / `Derived` / `Unverified` |
| `prov_activity` | **Activity**: one retrieval or rule run (`method`, `retrieved_at`, `source_url`) |
| `prov_agent` | **Agent**: the source that asserted, or the rule and its version that derived |
| `prov_derivation` | **wasDerivedFrom**: a Derived entity to the entities it came from |
| `launch`, `pad`, `stream`, `reference` | item rows, each pointing at its entity |
| `attachment` | a Stream or Reference attached to a subject (`subject_type`, `subject_id`; `launch` only in v1), and the retrieval that withdrew it, if one has |
| `attachment_field` | each field of the source's record that an attached item was seen in |
| `launch_previous` | a Launch's link to its previous try, with its own entity |
| `fact` | an inferred fact such as status `Scrubbed`, with optional `evidence` text; always Derived |
| `launch_history` | earlier target time and status values only |
| `stream_lookup` | poller bookkeeping, not provenance: which Stream lookups a Launch has had |

Classes never change: a stronger match is a new record. Default reads exclude Unverified by class
alone (`includeUnverified` opts in). A Scrubbed Launch's target time and status are frozen, whether
the status says Scrubbed or a Derived fact does.

### Events

Events (#28; spacewalks, dockings, landings) do not use the tables above. They have `event`, `event_launch`, `event_stream` and
`event_reference` (migration `0011_events.sql`), always Asserted by Launch Library 2, with the provenance in their own columns
([ADR-0011](../docs/adr/0011-events-have-their-own-tables-with-inline-provenance.md)). `src/events/` reads LL2's event shape,
keeps them by the Launch rules (a Month-or-finer date inside the window; a stored one that goes coarser or out of the window is
marked `in_window = 0`, not deleted) and holds the table that says which Events the list shows by default (`group`). `GET /events`
and `GET /events/:id` serve them (docs/api.md); the tick's Events step fills them (below).

## Polling Launch Library 2

`src/ll2/` implements [issue #4](https://github.com/crow50/rocket-junkie/issues/4) and
[ADR-0005](../docs/adr/0005-one-poll-level-two-cadences-status-and-precision-as-given.md). A cron
trigger runs a tick every minute. Each tick decides from the clock, the call budget and stored state
whether anything is due. Most ticks make no call.

| Module | Role |
| --- | --- |
| `settings.ts` | Reads and validates the settings below. Rejects any host but `ll.thespacedevs.com`, so `lldev` is never used. |
| `schedule.ts` | Holds the cadence (hot, idle and sweep), the sliding 60-minute call budget and the priorities. These are pure functions of an injected clock. |
| `client.ts` | Makes HTTP calls. Every call is checked against the budget and logged. It throws on 429 and 5xx and reads `Retry-After`. |
| `shape.ts` | Validates the shape of an LL2 launch object. A malformed launch object is skipped and counted. |
| `normalizers.ts` | Turns each launch object into records. A response is fetched once and passed to every normalizer. Holds the Launch-and-Pad normalizer; images will add their own. |
| `references.ts` | The References normalizer ([#10](https://github.com/crow50/rocket-junkie/issues/10)): which pages a response lists, and which it withdraws. See [the read API](../docs/api.md#references-from-ll2). |
| `streams.ts` | The Streams normalizer ([#7](https://github.com/crow50/rocket-junkie/issues/7)): which Streams a response lists, and which it withdraws. See [Streams](#streams). |
| `rocket.ts`, `rocket-detail.ts` | The rocket's configuration, boosters and landings from a `detailed` response, and the normalizer that keeps them ([#60](https://github.com/crow50/rocket-junkie/issues/60), [ADR-0008](../docs/adr/0008-rocket-detail-as-json-with-an-activity.md)). |
| `stream-lookups.ts` | Decides which detailed lookups for [Streams](#streams) are due. Pure functions of an injected clock. |
| `state.ts` | Holds the cursor, the freshness timestamps, backoff, the call log and each Launch's in-window and upcoming state. |
| `scrub.ts` | The scrub inference rule (#6), a pure function. See [Scrub inference](#scrub-inference). |
| `wake.ts` | When the next tick that can do anything is due, from the rules `planTick` uses. A tick before that time stops after reading one row ([ADR-0007](../docs/adr/0007-stored-read-copies-and-quiet-ticks.md)). |
| `poller.ts` | Runs one tick: the incremental poll, Stream lookups with a deadline, lookups of missing Launches, the sweep, then Stream lookups that can wait. A lease in `poll_state` keeps ticks from overlapping. |

**What is kept.** A Launch is kept if its target time is inside the window and its precision is Month
or finer. LL2's status (id, name, abbreviation) and its precision name are stored as given. A held
Launch that later becomes coarser than Month, or moves beyond the window, is marked outside the
window. It is not deleted. When a sweep misses a held Launch, the poller looks it up once by id. The
result marks it ended, outside the window, or gone.

**Freshness.** `poll_state` records the start of the last successful incremental poll
(`last_incremental_at`, which backs `dataAsOf`) and of the last successful sweep (`last_sweep_at`).
Each is written only after all of that poll's writes. During a 429 or 5xx the poller backs off,
honouring `Retry-After` or otherwise doubling the wait from 1 minute up to 60. While it backs off,
stored data stays as it is and the timestamps stop advancing.

**D1 queries per run.** Workers cap D1 queries per invocation: 50 on the Free plan and 1,000 on
Paid. The normalizers load a page's held Launches, Pads, poll state and References in a few queries,
and an unchanged record costs no write. A new Launch costs about ten queries, though, and each new
Reference about thirteen more (measured on the synthetic fixtures). So the first sweep of a full
window can exceed even the Paid plan's limit: a hundred Launches with two References each would need
about 3,600. A run that hits the limit fails part-way through, and each retry keeps what the earlier
attempts stored. This is not yet measured against real data (ADR-0005). Stream lookups meet the Free
plan's limit: in tests, a tick with a first lookup issued about 38 statements, plus 12 for each new
Stream and 13 for each new `info_urls` Reference. A lookup cut off part-way stays owed, and each
retry costs another LL2 call. The rocket normalizer ([#60](https://github.com/crow50/rocket-junkie/issues/60)) adds about 3 queries for each page of detailed lookups and 4 more for each Launch whose rocket detail changed, so a first lookup now issues about 45 statements before the Stream and Reference writes. Storing `next_due_at` is left out of a tick that has already used too many queries ([ADR-0007](../docs/adr/0007-stored-read-copies-and-quiet-ticks.md)).

**D1 cost.** The free plan limits the rows D1 reads and writes, so every request and every tick counts
its own, from the `meta` D1 returns with each query (`src/d1-meter.ts`), and logs the numbers (`d1`:
queries, rows read, rows written; never a query or a value). A tick that finds nothing due reads one
row and writes none. A tick that works stores when the next one can ([ADR-0007](../docs/adr/0007-stored-read-copies-and-quiet-ticks.md)),
and deleting the `next_due_at` row from `poll_state` makes the next tick plan in full. The read API
keeps a stored copy of each body in `read_cache`, valid for one `read_state.version`, which the
triggers of migration 0007 raise whenever a table the API reads changes: a `304` costs one row and a
repeat read two, however many Launches there are. A new table the API reads needs its triggers.

### Streams

[Issue #7](https://github.com/crow50/rocket-junkie/issues/7) and
[ADR-0006](../docs/adr/0006-stream-details-fetched-at-milestones.md). Regular polls stay at
`normal`, which carries no stream list, so a Launch gets `detailed` lookups by id:

| Lookup | When | Priority |
| --- | --- | --- |
| First | Once, when the target time is first known to the hour | Waits for spare budget |
| Early and late | About 24 hours and 1 hour before liftoff, once for each target time. One already past when the target time is first seen or moves is not made. | Before sweeps |
| Event | `webcast_live` turns true or false, or the Launch reaches an outcome | Before sweeps |

One lookup settles everything due for its Launch. A throttled lookup is retried after backing off; a
refused one (for example a 400) is dropped. A Scrubbed try gets no more lookups. "Spare budget" keeps
free, where the budget allows, enough calls for a sweep and two deadline lookups. Lookups are not
batched. The same lookups bring the Launch's `info_urls`, which become References
([#10](https://github.com/crow50/rocket-junkie/issues/10)).

Each distinct URL in a Launch's list is one Stream, attached with Asserted Provenance. Only a
`detailed` response can **withdraw** one that is no longer listed: it is kept, and never served. A
list in which no entry has an `http` or `https` URL is ignored. Images are not stored
([#30](https://github.com/crow50/rocket-junkie/issues/30)). Playback kind, hiding and ranking are
the pure rules in `src/streams.ts`; the [read API](../docs/api.md#stream-fields) describes them.

### Scrub inference

[Issue #6](https://github.com/crow50/rocket-junkie/issues/6) and ADR-0003. Each try is its own Launch,
but LL2 keeps one record per launch and has no structured scrub data. Whenever a poll, sweep or
lookup by id shows a held Launch's target time later than stored, `scrub.ts` decides between a
**delay** (an ordinary change, kept in history) and a **scrub**. It is a scrub only if all of these hold:

1. The try was under way: the response arrived at or after the stored target time minus L.
2. The new target is more than M beyond the stored window end, or beyond the target time when there is
   no window end. A coarser precision than stored (Time TBD, Date TBD, Month…) always counts.
3. Neither LL2's new status nor the stored one reports liftoff or an outcome (In Flight, Success,
   Failure, Partial Failure, Payload Deployed). An unseen status is not liftoff evidence.

A scrub records a Derived fact (status `Scrubbed`, rule `scrub-inference` version `1`) on the held
Launch, derived from it, with the LL2 response as its source and evidence text such as "Scrub
inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC". The
held Launch is then frozen and the next try is a new Launch with the same LL2 id, linked back to it.
When the new target is not one we keep (coarser than Month, or beyond the window), the next try is
created when LL2 next offers one. Nothing is inferred from silence, from LL2's free-text update notes,
or reversed later. L and M are starting guesses; the owner tunes them after watching real scrubs.

### Events

The tick's Events step (`src/events/poll.ts`, #28) runs after the Launch work and on its own clock, `poll_state.events_next_at`: a tick
before it does nothing here. A fetch is two calls, `events/upcoming` at detailed level (to the window's end) and `events/previous` at
normal level (the most recent 40, which keeps Events that have just happened), each counted as a lookup against the same hourly budget, so
when the budget is short it waits ten minutes. A throttled or failing LL2 backs the whole tick off, as for Launches. The next fetch is
five minutes on while an Event with an hour-or-better date is within `EVENTS_HOT_LEAD_MINUTES` of now, or its webcast is live, and an
hour on otherwise. The tick's wake time includes the next fetch, the moment an Event becomes hot and the moment one leaves the list
(its date, its duration and `EVENTS_RECENT_HOURS`); a tick that finds one has left makes the stored copies out of date once. The step
reads a response's Events with a few queries and writes them in batches, and a replayed response writes nothing.
An Event's pages (`info_urls`) become References by the Launch rules: https only, never a host in `REFERENCE_SOCIAL_HOSTS`, and of a type in
`LL2_REFERENCE_LINK_TYPES` or `Official Press Kit`; the others are counted by reason in the store's report.

### Pad and landing-site weather

Each tick first reads one row (`poll_state.weather_next_due`); only when it is due does the Worker look for pads of upcoming
Launches (live tries, within `WEATHER_DAYS`) and the landing sites of their boosters that have coordinates (a landing zone on land; a drone
ship moves and has none) whose forecast is missing or expired, at most `WEATHER_PADS_PER_TICK` of them. Coordinates within a kilometre are one place
(`src/weather/place.ts`), so a pad and a landing site that close are one fetch and one row.
`src/weather/` holds the two clients: the National Weather Service (the point, then its forecast grid's `skyCover`) for a pad in
the US, MET Norway's Locationforecast (`cloud_area_fraction`) otherwise or when the Service does not cover the place. Both
are called with the pad's public coordinates (cut to four decimals) and a `User-Agent` of `APP_NAME/VERSION (CONTACT_URL)`, retry
once on a 5xx, and have their `Expires` honoured (kept between 15 minutes and 6 hours). A forecast is stored in `place_weather`
as hourly points; a failed fetch keeps the old one and tries again in 15 minutes. The read API's `weather`, and the `weather` of each landing in `rocketDetail`, is the point nearest the
Target time (docs/api.md). No phone, and nothing about a user, is involved.

### Pictures from NASA's library

For the Launches and Events that NASA is involved in, the Worker keeps the metadata of pictures from NASA's image and video library
([#31](https://github.com/crow50/rocket-junkie/issues/31); `src/imagery/`, migration 0012, ADR-0012). It uses no key and keeps no files: the phone
loads a picture straight from NASA's storage. Like the weather step it reads one row (`poll_state.nasa_next_due`) and stops when nothing is due.
A Launch (its live try, with a mission name and a Target time that is not Date TBD) or an Event (with a name and a date) is searched when its time
comes within `NASA_IMAGES_HORIZON_DAYS`, again `NASA_IMAGES_LEAD_HOURS` before it, and daily for `NASA_IMAGES_AFTER_DAYS` after it. One search is made
for each name to look for (up to four): a mission name in full, with a trailing parenthesis removed and as the text inside it, and for an Event also its
own name and the missions of the Launches it is about. The rule that keeps an item is in `src/imagery/match.ts` and docs/api.md: a keyword equal to
the name (normalised), a date from 60 days before to 14 days after, a credit starting with `NASA`, and an image. At most `NASA_IMAGES_MAX` are kept for
one Launch or Event, newest first; what no longer matches (a moved Target time, a picture the library dropped) is removed, and a repeated search that
finds the same writes nothing. A failure keeps what is stored and is retried after 15 minutes, then 30, up to 6 hours. A day's library requests are
capped at `NASA_IMAGES_DAILY_REQUESTS` (UTC day). Each picture's Provenance is Derived and lists the inputs that matched.

### Third-party YouTube streams

`src/youtube/` (#9, ADR-0013, migration 0013) attaches broadcasts of the allowlisted channels (`YOUTUBE_CHANNELS`: Spaceflight Now and NASASpaceflight) to Launches as Derived Streams.
It does nothing without the `YOUTUBE_API_KEY` secret (`npx wrangler secret put YOUTUBE_API_KEY`), so a Preview, which holds no secrets, never calls YouTube. Like the weather step it reads one row
(`poll_state.yt_next_due`) and stops when nothing is due. While a Launch with an hour-or-better Target time is within `YOUTUBE_LEAD_HOURS` it reads each channel's public RSS feed at most every
`YOUTUBE_FEED_INTERVAL_MINUTES`, and checks every new or changed entry with `videos.list` (part `snippet,liveStreamingDetails`, up to 50 ids a call, 1 unit; never `search.list`). A video matched to a Launch
within `YOUTUBE_LIVE_LEAD_HOURS` of liftoff is checked again every `YOUTUBE_CHECK_INTERVAL_MINUTES` until its stream ends. The rule (`match.ts`, docs/api.md "Streams matched from YouTube"): an allowlisted channel,
a start inside the window (`YOUTUBE_WINDOW_BEFORE_HOURS` and `_AFTER_HOURS`), a name signal in the title or description or a stated UTC liftoff time within `YOUTUBE_LIFTOFF_TOLERANCE_MINUTES`, and no second
Launch that fits. A video LL2 already lists is never added again. Calls stop at `YOUTUBE_DAILY_UNITS` (the UTC day) while stored data keeps being served. A failure (no key aside) stops that run's checks, leaves everything stored
alone and is retried after 15 minutes, then 30, up to 6 hours. What was fetched from YouTube is cleared at most `YOUTUBE_RETENTION_DAYS` (30) after it was fetched. A run that has work uses a few dozen D1 queries;
on the Free plan's 50 queries an invocation, a tick that also ingests a whole LL2 window can pass them (see ADR-0007).

### Settings

All settings are vars in `wrangler.jsonc`, except the API key (`LL2_API_KEY`) and the FCM service account
(`FCM_SERVICE_ACCOUNT`), which are Worker secrets, and the optional `PUSH_TOPIC_PREFIX` var. Push is off
without the secret: see [docs/push.md](../docs/push.md).

| Setting | Default | Meaning |
| --- | --- | --- |
| `APP_NAME` | `RocketJunkie` | The first part of the `User-Agent`: `APP_NAME/VERSION (CONTACT_URL)` |
| `CONTACT_URL` | `https://github.com/crow50` | The owner's contact URL. The poller refuses to run while it is empty. |
| `LL2_BASE_URL` | `https://ll.thespacedevs.com` | Must be https on the allow-list. `lldev` is rejected because its data is stale. |
| `LL2_API_VERSION` | `2.3.0` | Pinned |
| `LL2_DETAIL_LEVEL` | `normal` | Named in every poll request |
| `LL2_WINDOW_DAYS` | `90` | How far ahead Launches are kept |
| `LL2_CALLS_PER_HOUR` | `15` | Sliding 60-minute budget of our own calls. An API key does not raise it; raise it yourself to match the paid tier. |
| `LL2_HOT_INTERVAL_MINUTES` | `5` | Time between incremental polls while a Launch is hot |
| `LL2_IDLE_INTERVAL_MINUTES` | `60` (`wrangler.jsonc` sets `20`) | Time between incremental polls otherwise. Keep it well under the app's 30-minute stale threshold, or the app warns that data is out of date between polls. |
| `LL2_SWEEP_INTERVAL_MINUTES` | `360` | Time between full sweeps of the window |
| `LL2_HOT_LEAD_MINUTES` | `120` | A Launch is hot this long before an hour-or-better target time, and after that time until a final outcome is recorded |
| `LL2_CURSOR_OVERLAP_MINUTES` | `5` | Subtracted from the last successful incremental poll's start time to form the changed-since cursor |
| `LL2_SCRUB_LEAD_MINUTES` | `360` | Scrub inference, L: a try is under way from this long before its target time |
| `LL2_SCRUB_MARGIN_MINUTES` | `360` | Scrub inference, M: a move is a scrub only if the new target is more than this beyond the stored window end |
| `LL2_REFERENCE_LINK_TYPES` | `Official Page` | Comma-separated LL2 types of a Launch's `info_urls` entries that become References |
| `REFERENCE_SOCIAL_HOSTS` | social media and video hosts, as in `wrangler.jsonc` | Comma-separated hosts, with their subdomains, never made References |
| `LL2_RECENT_HORIZON_HOURS` | `48` | How long a Launch that flew or was scrubbed stays in the list after its Target time (#47). A whole number of hours. |
| `EVENTS_POLLING` | off if unset; `on` in `wrangler.jsonc` | Whether the tick fetches Events from LL2 (#28). Off in tests, which count every LL2 call. |
| `EVENTS_IDLE_INTERVAL_MINUTES` | `60` | Time between Events fetches when no Event is near |
| `EVENTS_HOT_INTERVAL_MINUTES` | `5` | Time between Events fetches while an Event with an hour-or-better date is within the hot lead of now, or its webcast is live |
| `EVENTS_HOT_LEAD_MINUTES` | `120` | How far either side of its date an Event is hot |
| `EVENTS_RECENT_HOURS` | `24` | How long after it ends an Event stays in `GET /events` (#28). A whole number of hours. |
| `LL2_STREAM_EARLY_LOOKUP_MINUTES` | `1440` | Streams: how long before liftoff the early lookup is made |
| `LL2_STREAM_LATE_LOOKUP_MINUTES` | `60` | Streams: how long before liftoff the late lookup is made |
| `LL2_STREAM_TYPE_ORDER` | *(the eight LL2 types)* | Comma-separated LL2 type names, best first |
| `LL2_STREAM_LAST_TYPES` | `Recap` | Types ranked last |
| `LL2_STREAM_LAST_PUBLISHERS` | `The Space Devs` | Publishers ranked last, matched exactly |
| `LL2_STREAM_PRIORITY` | `higher-first` | Which way LL2's priority runs: `higher-first` or `lower-first`. Unconfirmed until real captures. |
| `WEATHER_FORECASTS` | `on` | `off` stops the forecast fetches (issue #16). They also stop while `CONTACT_URL` is empty. |
| `WEATHER_DAYS` | `7` | Pads of Launches within this many days get a forecast |
| `WEATHER_PADS_PER_TICK` | `3` | Forecasts fetched in one tick, so a tick stays within the Worker's subrequest limit |
| `NASA_IMAGES` | `on` | `off` stops the searches of NASA's image library (issue #31). They also stop while `CONTACT_URL` is empty. |
| `NASA_IMAGES_HORIZON_DAYS` | `14` | A Launch or Event is first searched when its time is this many days away |
| `NASA_IMAGES_LEAD_HOURS` | `24` | Searched again this many hours before it |
| `NASA_IMAGES_AFTER_DAYS` | `7` | Then once a day for this many days after it |
| `NASA_IMAGES_WINDOW_BEFORE_DAYS`, `NASA_IMAGES_WINDOW_AFTER_DAYS` | `60`, `14` | A picture's date must be from this many days before to this many after the time |
| `NASA_IMAGES_MAX` | `12` | Pictures kept for one Launch or Event, newest first |
| `NASA_IMAGES_DAILY_REQUESTS` | `100` | Library requests a day, over everything; the library's own limit is not documented, so this is gentle |
| `NASA_IMAGES_PER_TICK` | `2` | Launches and Events searched in one tick |
| `YOUTUBE_API_KEY` | *(secret, unset)* | A YouTube Data API key restricted to that API. Without it nothing is fetched or matched. Never logged or committed. |
| `YOUTUBE_STREAMS` | `on` | `off` stops third-party stream matching even with a key (issue #9). |
| `YOUTUBE_CHANNELS` | *(Spaceflight Now, NASASpaceflight)* | The allowlist: `channel id:name` pairs, comma-separated |
| `YOUTUBE_LEAD_HOURS` | `48` | Feeds are read while a Launch with an hour-or-better Target time is within this many hours |
| `YOUTUBE_FEED_INTERVAL_MINUTES`, `YOUTUBE_CHECK_INTERVAL_MINUTES` | `15`, `5` | Feed reads at most this often; matched videos near liftoff are checked this often |
| `YOUTUBE_LIVE_LEAD_HOURS` | `2` | A matched video is checked every 5 minutes from this long before liftoff, until its stream ends |
| `YOUTUBE_WINDOW_BEFORE_HOURS`, `YOUTUBE_WINDOW_AFTER_HOURS` | `8`, `1` | The window around the Target time a video's start must fall in |
| `YOUTUBE_LIFTOFF_TOLERANCE_MINUTES` | `10` | A UTC liftoff time stated in a description counts within this of the Target time |
| `YOUTUBE_DAILY_UNITS` | `2000` | YouTube API units a day (a `videos.list` call is 1); well under the 10,000 default quota |
| `YOUTUBE_RETENTION_DAYS` | `30` | What was fetched from YouTube is cleared this long after it was fetched (30 is the most the API terms allow) |
| `YOUTUBE_STREAMS_IN_LIST` | `off` | `on` lets `GET /launches` carry these Streams; off until the owner decides (ADR-0013) |
| `LL2_API_KEY` | *(secret, unset)* | The Space Devs API key, sent as `Authorization: Token ...`. Set it with `npx wrangler secret put LL2_API_KEY`. It is never logged or committed. |

When the budget runs short, Stream lookups that can wait give way first, then sweeps, then the other
lookups. Incremental polls slow down last. Incremental polls can use the whole budget, while sweeps
and lookups only share what is left after reserving the incremental polls the current cadence needs.

### Owner's steps

1. Choose the contact URL and set `CONTACT_URL` in `wrangler.jsonc` (done).
2. Capture real LL2 responses and commit them as fixtures. The `normal` sample, the changed-since
   sample and a lookup by id are captured (2026-12-19). Detailed lookups are captured too, for References (#10) and Streams (#7).
   `LL2_STREAM_PRIORITY` is still unconfirmed: see the note in `test/streams-real.test.ts`. The commands and what to check are in
   [`test/fixtures/ll2/README.md`](test/fixtures/ll2/README.md). The poller's tests still run on
   synthetic fixtures.
3. After [#24](https://github.com/crow50/rocket-junkie/issues/24), set the API key with
   `npx wrangler secret put LL2_API_KEY` and raise `LL2_CALLS_PER_HOUR` to the paid tier's limit.
