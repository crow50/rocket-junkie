# Read API

The backend's read API for upcoming Launches (#5). It serves what the poller (#4) stores from
Launch Library 2 (LL2), with each item's Provenance and how fresh the data is. Terms follow
[`CONTEXT.md`](../CONTEXT.md). Decisions are in [`docs/adr/`](adr/).

| Route | Response |
| --- | --- |
| `GET /launches` | The upcoming Launches, in Target time order, with `dataAsOf` |
| `GET /launches/:id` | One Launch by its id, with `dataAsOf` |
| `GET /events` | The Events the list shows, in date order, with `dataAsOf` |
| `GET /events/:id` | One Event by its id, with `dataAsOf` |
| `GET /health` | `{"version": "<commit>"}`, or `dev`. Not part of this contract; the app shows it in Settings, and copes without it |

Each route answers only `GET` and takes no query parameters. The [security baseline](security.md)
applies to every route: HTTPS only, at most 60 requests per client per minute, no CORS, and these
errors:

| Status | When |
| --- | --- |
| `304` | The request's `If-None-Match` names the current ETag (see [Caching](#caching)) |
| `400` | The request has a query parameter |
| `403` | The request is plain `http` |
| `404` | No such route, or no Launch with that id |
| `405` | Any method other than `GET` (the `Allow` header says `GET`) |
| `429` | The client exceeded its rate limit (`Retry-After: 60`) |
| `500` | Something failed on our side |

Error bodies are short plain text and not part of the contract.

## Freshness: `dataAsOf`

Every response carries `dataAsOf`: the moment the last successful poll of LL2 started (an
incremental poll or a full sweep, whichever is later), as an ISO 8601 UTC timestamp. A failed poll
leaves it unchanged. It is `null` until a poll has succeeded, and the list is then empty.

The poller polls about once an hour, and every 5 minutes while a Launch is within 2 hours of its
Target time ([ADR-0005](adr/0005-one-poll-level-two-cadences-status-and-precision-as-given.md)).
If `dataAsOf` is much older than that, polling is failing. The client should tell the viewer that
the data may be out of date rather than show it as current.

## Caching

Every `200` response has a strong `ETag` and `Cache-Control: no-cache`. The ETag is made from what the body is made from (the stored data, `dataAsOf` and the deploy's settings), not from the body's bytes, so the server can answer a `304` without building the body ([ADR-0007](adr/0007-stored-read-copies-and-quiet-ticks.md)).
A client may keep a response, but must revalidate it each time it uses it. To revalidate, it sends
the stored ETag in `If-None-Match` (one ETag, or a comma-separated list). If the response would be
the same, the answer is `304 Not Modified` with the same `ETag` and no body. The body includes
`dataAsOf`, so every successful poll changes the ETag, even when no Launch changed. The ETag of a
Launch's page also changes when any Launch changes, not only that one.

## `GET /launches`

Lists the Launches the poller holds as upcoming. LL2's upcoming feed keeps a Launch for a while
after liftoff, so a Launch can be listed with an outcome such as `Launch Successful`. It leaves the
list once the poller learns it has ended (ADR-0005). Each Launch is listed once: where several tries
share an LL2 record, only the latest try is listed
([ADR-0004](adr/0004-provenance-on-attachments-and-limited-history.md)), with one exception below.

**Recent Launches** ([#47](https://github.com/crow50/rocket-junkie/issues/47)) stay in the list beside the upcoming
ones, so a client can show them as Recent without waiting for the poller to learn they have ended: a Launch whose latest
try has an outcome (`success` or `failure`), and any try we inferred Scrubbed, even though a later try has replaced it
(that later try's `previousLaunchId` points back to it), as long as its `targetTime` is within the horizon, 48 hours
by default (`LL2_RECENT_HORIZON_HOURS`, backend/README.md). A stored body does not change with the clock, so the
poller wakes when the next one ages out and makes the stored copies out of date once; a poll that changes nothing does not.

Launches are ordered by Target time, then by id. Date TBD and Time TBD Launches are in the same
list, at their placeholder Target time. The app shows Date TBD Launches separately, with no
countdown, using the flags below.

<!-- example: GET /launches -->
```json
{
  "dataAsOf": "2026-12-10T12:00:00.000Z",
  "launches": [
    {
      "id": "1",
      "name": "Falcon 9 Block 5 | Starlink Group 12-1",
      "status": "Go for Launch",
      "statusAbbrev": "Go",
      "state": "go",
      "overdueAfter": "2026-12-12T07:45:00.000Z",
      "targetTime": "2026-12-12T03:15:00Z",
      "targetTimePrecision": "Minute",
      "dateTbd": false,
      "timeTbd": false,
      "windowStart": "2026-12-12T03:15:00Z",
      "windowEnd": "2026-12-12T07:45:00Z",
      "rocket": "Falcon 9 Block 5",
      "rocketDetail": null,
      "weather": null,
      "agency": "SpaceX",
      "mission": "Starlink Group 12-1",
      "missionDescription": "A batch of satellites for the Starlink mega-constellation.",
      "pad": {
        "name": "Space Launch Complex 40",
        "latitude": 28.56194122,
        "longitude": -80.57735736
      },
      "streams": [],
      "references": [
        {
          "id": "1",
          "url": "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40",
          "title": null,
          "kind": "wikipedia",
          "about": "pad",
          "aboutName": "Space Launch Complex 40",
          "provenance": {
            "class": "Asserted",
            "agent": {
              "kind": "source",
              "name": "Launch Library 2",
              "version": null
            },
            "method": "ll2-sweep",
            "retrievedAt": "2026-12-10T12:00:00.000Z",
            "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
            "fields": ["pad.wiki_url"]
          }
        },
        {
          "id": "2",
          "url": "https://www.google.com/maps?q=28.56194122,-80.57735736",
          "title": null,
          "kind": "map",
          "about": "pad",
          "aboutName": "Space Launch Complex 40",
          "provenance": {
            "class": "Asserted",
            "agent": {
              "kind": "source",
              "name": "Launch Library 2",
              "version": null
            },
            "method": "ll2-sweep",
            "retrievedAt": "2026-12-10T12:00:00.000Z",
            "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
            "fields": ["pad.map_url"]
          }
        }
      ],
      "scrub": null,
      "previousLaunchId": null,
      "nextLaunchId": null,
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "ll2-sweep",
        "retrievedAt": "2026-12-10T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/"
      }
    },
    {
      "id": "2",
      "name": "Electron | Synthetic Payload A",
      "status": "To Be Determined",
      "statusAbbrev": "TBD",
      "state": "to-be-confirmed",
      "overdueAfter": "2026-12-21T00:00:00.000Z",
      "targetTime": "2026-12-20T00:00:00Z",
      "targetTimePrecision": "Day",
      "dateTbd": false,
      "timeTbd": true,
      "windowStart": "2026-12-20T00:00:00Z",
      "windowEnd": "2026-12-20T00:00:00Z",
      "rocket": "Electron",
      "rocketDetail": null,
      "weather": null,
      "agency": "Rocket Lab",
      "mission": "Synthetic Payload A",
      "missionDescription": "A test payload.",
      "pad": {
        "name": "Launch Complex 39A",
        "latitude": 28.60822681,
        "longitude": -80.60428186
      },
      "streams": [],
      "references": [],
      "scrub": null,
      "previousLaunchId": null,
      "nextLaunchId": null,
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "ll2-sweep",
        "retrievedAt": "2026-12-10T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000002/"
      }
    },
    {
      "id": "3",
      "name": "Falcon Heavy | Synthetic TBC",
      "status": "To Be Confirmed",
      "statusAbbrev": "TBC",
      "state": "to-be-confirmed",
      "overdueAfter": null,
      "targetTime": "2027-01-15T00:00:00Z",
      "targetTimePrecision": "Month",
      "dateTbd": true,
      "timeTbd": false,
      "windowStart": "2027-01-15T00:00:00Z",
      "windowEnd": "2027-01-15T00:00:00Z",
      "rocket": "Falcon Heavy",
      "rocketDetail": null,
      "weather": null,
      "agency": "SpaceX",
      "mission": null,
      "missionDescription": null,
      "pad": {
        "name": "Launch Complex 39A",
        "latitude": 28.60822681,
        "longitude": -80.60428186
      },
      "streams": [],
      "references": [],
      "scrub": null,
      "previousLaunchId": null,
      "nextLaunchId": null,
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "ll2-sweep",
        "retrievedAt": "2026-12-10T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000008/"
      }
    }
  ]
}
```

## `GET /launches/:id`

Returns one Launch by its id, in the same shape as in the list, under `launch`. The id is ours, not
LL2's ([ADR-0003](adr/0003-provenance-first-data-model.md)), and is a positive integer written in
decimal. A Launch that has ended is still returned, so a client can update a Launch it already
shows. An unknown id, an id in any other form, or an Unverified Launch gets `404`.

<!-- example: GET /launches/1 -->
```json
{
  "dataAsOf": "2026-12-10T12:00:00.000Z",
  "launch": {
    "id": "1",
    "name": "Falcon 9 Block 5 | Starlink Group 12-1",
    "status": "Go for Launch",
    "statusAbbrev": "Go",
    "state": "go",
    "overdueAfter": "2026-12-12T07:45:00.000Z",
    "targetTime": "2026-12-12T03:15:00Z",
    "targetTimePrecision": "Minute",
    "dateTbd": false,
    "timeTbd": false,
    "windowStart": "2026-12-12T03:15:00Z",
    "windowEnd": "2026-12-12T07:45:00Z",
    "rocket": "Falcon 9 Block 5",
    "rocketDetail": null,
    "weather": null,
    "agency": "SpaceX",
    "mission": "Starlink Group 12-1",
    "missionDescription": "A batch of satellites for the Starlink mega-constellation.",
    "pad": {
      "name": "Space Launch Complex 40",
      "latitude": 28.56194122,
      "longitude": -80.57735736
    },
    "streams": [
      {
        "id": "1",
        "url": "https://www.youtube.com/watch?v=exampleVid1",
        "title": "Starlink Mission",
        "publisher": null,
        "ll2Type": null,
        "language": null,
        "playbackKind": "youtube",
        "hidden": false,
        "hiddenReason": null,
        "live": false,
        "startTime": null,
        "endTime": null,
        "provenance": {
          "class": "Derived",
          "agent": {
            "kind": "rule",
            "name": "stream-match",
            "version": "1"
          },
          "method": "channel+window+mission",
          "retrievedAt": "2026-12-11T02:30:00.000Z",
          "sourceUrl": null
        }
      }
    ],
    "references": [
      {
        "id": "1",
        "url": "https://en.wikipedia.org/wiki/Cape_Canaveral_Space_Launch_Complex_40",
        "title": null,
        "kind": "wikipedia",
        "about": "pad",
        "aboutName": "Space Launch Complex 40",
        "provenance": {
          "class": "Asserted",
          "agent": {
            "kind": "source",
            "name": "Launch Library 2",
            "version": null
          },
          "method": "ll2-sweep",
          "retrievedAt": "2026-12-10T12:00:00.000Z",
          "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
          "fields": ["pad.wiki_url"]
        }
      },
      {
        "id": "2",
        "url": "https://www.google.com/maps?q=28.56194122,-80.57735736",
        "title": null,
        "kind": "map",
        "about": "pad",
        "aboutName": "Space Launch Complex 40",
        "provenance": {
          "class": "Asserted",
          "agent": {
            "kind": "source",
            "name": "Launch Library 2",
            "version": null
          },
          "method": "ll2-sweep",
          "retrievedAt": "2026-12-10T12:00:00.000Z",
          "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
          "fields": ["pad.map_url"]
        }
      }
    ],
    "scrub": null,
    "previousLaunchId": null,
    "nextLaunchId": null,
    "timeline": null,
    "images": [],
    "provenance": {
      "class": "Asserted",
      "agent": {
        "kind": "source",
        "name": "Launch Library 2",
        "version": null
      },
      "method": "ll2-sweep",
      "retrievedAt": "2026-12-10T12:00:00.000Z",
      "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/"
    }
  }
}
```

## The Launch object

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | Our id for this try. Use it as an opaque string. |
| `name` | string | As LL2 gives it. |
| `status` | string or null | LL2's status name, exactly as given ([ADR-0005](adr/0005-one-poll-level-two-cadences-status-and-precision-as-given.md)). Values not seen before pass through, so a client must handle any string. |
| `statusAbbrev` | string or null | LL2's abbreviation for the status, as given. |
| `targetTime` | string or null | The Target time, ISO 8601 UTC, as LL2 gives it. For Date TBD and Time TBD it is a placeholder, not a moment. |
| `targetTimePrecision` | string or null | LL2's precision name, exactly as given (for example `Second`, `Hour`, `Day`, `Month`). Values not seen before pass through. |
| `state` | string | The category of `status`, decided by the Worker so a status LL2 adds later needs no app release: `go`, `to-be-confirmed`, `hold`, `in-flight`, `success`, `failure`, `scrubbed` or `unknown`. Go for Launch is `go`; To Be Confirmed and To Be Determined are `to-be-confirmed`; On Hold is `hold`; Launch in Flight is `in-flight`; Launch Successful and Payload Deployed are `success`; Launch Failure and Launch was a Partial Failure are `failure`. A try we inferred Scrubbed is `scrubbed` whatever `status` says. A status we have not seen is `unknown`, and `status` still has its name as LL2 gave it. |
| `overdueAfter` | string or null | When the Launch becomes overdue (its time and window have passed with no news): ISO 8601 UTC, to compare with the server's time. At or after it, the Launch is overdue. The later of `targetTime` and `windowEnd`; for Time TBD, the end of the `targetTime`'s UTC day. `null` when it never is: `success`, `failure`, `scrubbed`, `in-flight`, Date TBD, or no `targetTime`. It is an instant, not a flag, because the body is a stored copy and must not change with the clock. |
| `dateTbd` | boolean | Date TBD: the day is not known. No countdown, no alerts. |
| `timeTbd` | boolean | Time TBD: the day is known but the hour is not. No countdown, no alerts. |
| `windowStart`, `windowEnd` | string or null | The launch window, ISO 8601 UTC. |
| `rocket` | string or null | The rocket's name. |
| `rocketDetail` | object or null | The rocket's configuration, its boosters and their landings (see [Rocket detail](#rocket-detail)). `null` until the Launch has had a detailed lookup. |
| `agency` | string or null | The launch service provider's name. |
| `mission`, `missionDescription` | string or null | The mission's name and description. |
| `pad` | object or null | The Pad: `name`, `latitude`, `longitude` (degrees; either may be null). |
| `weather` | object or null | The forecast sky cover at the Pad for the Target time (see [Weather](#weather)). `null` when there is no forecast, the time is not known to the hour, or the forecast does not reach it. |
| `streams` | array | Streams attached to the Launch (see below). Empty if none. |
| `references` | array | References attached to the Launch (see below). Empty if none. |
| `scrub` | object or null | Set when this try was inferred Scrubbed (see [Scrubbed tries](#scrubbed-tries)); otherwise `null`. |
| `timeline` | object or null | Only in `GET /launches/:id`, not in the list. The Launch's planned timeline (see [Timeline](#timeline)). `null` until a detailed lookup has shown one. |
| `images` | array | Only in `GET /launches/:id`, not in the list. Pictures from NASA's image library that matched this Launch (see [Images from NASA](#images-from-nasa)). Empty if none. |
| `previousLaunchId` | string or null | The id of the scrubbed try this one follows, if any. |
| `nextLaunchId` | string or null | The id of the try that followed this one after its scrub, if any yet. |
| `provenance` | object | Where the Launch's fields came from (see below). |

A field that does not apply to a Launch is `null`; fields are never left out.

### Weather

The Worker fetches forecast sky cover for the places of upcoming Launches ([#16](https://github.com/crow50/rocket-junkie/issues/16)): their Pads, and the
landing sites of their boosters that have coordinates. It uses the National Weather Service for a place in the US and MET Norway for any other (or one
the Service does not cover). Here "in the US" is a rectangle around the states and territories (latitude 17 to 72, longitude -180 to
-64): a Pad in Canada or Mexico inside it is asked of the Service, which has no forecast there and answers 404, and then of MET Norway.
That is harmless for a Pad, a public place, and the phone's own "Weather where you are" is stricter: it sends a place to the Service
only if it is in the US itself, by an outline (docs/error-reporting.md). It uses public coordinates only, so the services see the Worker's address and a launch or landing site, never a phone or its user.
Places within a kilometre of each other are one place: a Pad and a landing site that close (Starship returning to its tower, a landing zone beside its
pad) share one stored forecast and one fetch, and each reads that forecast at the Launch's Target time.
A forecast is kept until the service's own `Expires` (kept between 15 minutes and 6 hours); a failed fetch keeps the old
one and is tried again in 15 minutes. `weather` carries the forecast hour nearest the Target time, if it is within 90 minutes:

| Field | Type | Meaning |
| --- | --- | --- |
| `skyCoverPercent` | number | Forecast sky cover over the Pad, 0 to 100. |
| `forecastFor` | string | The forecast hour it is for, ISO 8601 UTC. |
| `source` | string | `National Weather Service` or `MET Norway`. |
| `credit` | string or null | Text to show with it. MET Norway asks for credit under CC BY 4.0; the Service asks for none. |
| `provenance` | object | Always Asserted, by `source`, `method` `forecast`; `retrievedAt` is when the Worker fetched it. |

It is the weather at the Pad, not over the viewer: a viewer far away has their own sky.

**Landings.** Each `landing` in `rocketDetail` has `latitude` and `longitude` (Launch Library 2's, null for a drone ship, which moves, and for any landing it gives
no coordinates for) and `weather`: the same object as above for the landing site, read at the Launch's Target time (the landing follows liftoff by minutes).
`weather` is `null` without coordinates, or without a forecast. It is added when the response is built from the stored forecasts, so it is not part of the
stored detail, and the example under [Rocket detail](#rocket-detail) shows `null`.

### Server time

The server's time is the HTTP `Date` header, on both `200` and `304` answers: the body is a stored copy and holds no clock. Compare `overdueAfter` with it, not with the phone's own clock. A client falls back to its own clock only when the header is missing.

### Date TBD and Time TBD

They are derived from `targetTimePrecision`. At most one of the two flags is true.

| Precision | `dateTbd` | `timeTbd` |
| --- | --- | --- |
| `Second`, `Minute`, `Hour` (hour or better: dated) | `false` | `false` |
| `Morning`, `Afternoon`, `Day` (the day is known) | `false` | `true` |
| Anything coarser (`Week`, `Fortnight`, `Month`, `Quarter`, `Half`, `Year`, …), a name not seen before, or no Target time | `true` | `false` |

A precision name not seen before counts as Date TBD, so an unknown value never produces a
countdown. The names are kept in `backend/src/ll2/precision.ts`.

### Streams and References

Each item has a `url`, a `title` (which may be null) and a `provenance`. A Stream's other fields are
[below](#stream-fields). A Reference also has `id`, `kind`, `about` and `aboutName`:

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | Our id for the Reference. Use it as an opaque string. |
| `url` | string | The page. |
| `title` | string or null | The source's title for the page, if it gave one. |
| `kind` | string or null | `official` (an official page), `wikipedia` or `map`. A client should show a `null` or unknown `kind` as a plain page. |
| `about` | string or null | What the page is about: `launch`, `rocket`, `agency`, `pad` or `program`. |
| `aboutName` | string or null | That thing's name, so a client can label the page ("Falcon 9 · Wikipedia"). |

References keep the order in which they were attached; Streams are [ranked](#stream-order). The
`provenance` is that of the attachment: how the item came to be attached to this Launch, which is what the "Why am I seeing this?" sheet
explains. A Reference's `provenance` also has `fields`, an array naming every field of the source's
record the page was seen in, alphabetically; it is empty for a source that is not such a record. An
item is left out when its attachment or the item itself is Unverified (ADR-0004), or when it has been
withdrawn.

#### Stream fields

Streams come from LL2's stream list (and, matched by rule, from YouTube: see below), which the poller reads at set moments (see the
[backend README](../backend/README.md#streams)), so they can lag LL2. A Stream that LL2 stops
listing is withdrawn and no longer appears here.

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | Our id for this Stream. Use it as an opaque string. |
| `url` | string | As LL2 gives it. Always `http` or `https` for a Stream from LL2. |
| `title` | string or null | As LL2 gives it. |
| `publisher` | string or null | As LL2 gives it. |
| `ll2Type` | object or null | LL2's own classification, `{ "id", "name" }`, for example `Official Webcast`. Show it as LL2's: we make no claim of our own that a Stream is official. Names not seen before pass through. |
| `language` | string or null | LL2's name for the language. |
| `playbackKind` | string | `youtube`: a video id can be read from the URL (`watch?v=`, `youtu.be/`, `/live/`, `/embed/`), so it can be embedded. `open_link`: open the URL. `direct` is reserved and not produced yet. |
| `hidden` | boolean | Hide this Stream by default. |
| `hiddenReason` | string or null | Why it is hidden, to show as is. Set for links to X (`x.com`, `twitter.com`). |
| `live` | boolean | LL2 says this Stream is live. Always `false` when LL2 says the Launch's webcast is not on, and on a scrubbed try. For a Stream we matched from YouTube (below), YouTube says it, not LL2's flag, and it is `false` on a scrubbed try. |
| `startTime`, `endTime` | string or null | As LL2 gives them, ISO 8601. |
| `provenance` | object | See above. |

#### Streams matched from YouTube

A third-party broadcast on an allowlisted channel (Spaceflight Now and NASASpaceflight, in the Worker's settings) is attached to a Launch as a
Stream of our own when a deterministic rule says it belongs to it ([#9](https://github.com/crow50/rocket-junkie/issues/9),
[ADR-0013](adr/0013-youtube-data-is-kept-at-most-30-days.md), `backend/src/youtube/match.ts`). It is never fuzzy: all of these must hold, and a
video that fits more than one Launch is attached to none. The Stream is:

- `playbackKind` `youtube`, `publisher` the channel's name, `ll2Type` `null` (LL2's classification is LL2's; we do not put ours in it), and ranked as an
  Unofficial Webcast. A client labels it as a third-party Stream matched by us.
- `provenance` `Derived`: `agent` is the rule `stream-match` with its `version`, `method` is `channel+window+name-signal`, `sourceUrl` is the video's
  page, and `inputs` names what matched, in our own terms and never YouTube's text: `channelId` and `channelName`, `videoId`, `startTime` (the video's
  scheduled start, or its actual start once live; never the feed's published time), `windowStart` and `windowEnd` (by default from 8 hours before to 1 hour
  after the Target time), `signal` (`mission-name-in-title`, `mission-name-in-description` or `liftoff-time-in-description`), `nameForm` (the Launch's mission name
  `mission-name` in full, `mission-name-without-parenthesis`, or `mission-name-parenthesis-text`; `null` for a stated liftoff time), `name` (that form) and
  `statedLiftoff` (the UTC liftoff time the description stated, within 10 minutes of the Target time, for that signal).
- Never the same video as one LL2 lists for the Launch, whatever the URL form (`watch`, `youtu.be`, `live`, `embed`).
- **Only on `GET /launches/:id`.** `GET /launches` leaves these Streams out until the owner decides that a list screen, which carries an ad, may show
  anything YouTube-derived (YouTube's rules on ads and YouTube data); the setting is `YOUTUBE_STREAMS_IN_LIST`, `off` by default.
- `title`, `startTime`, `endTime` and `live` are YouTube's, kept at most 30 calendar days after they were last fetched: they are refreshed while the Launch
  is near and then become `null`. The id, the URL, the publisher and the Provenance stay.

#### Stream order

The array is ranked, best first. Hidden Streams are ranked like the rest, so a client that shows
only unhidden ones keeps the order.

1. By LL2 type: Official Webcast, Official Re-stream, Unofficial Webcast, Unofficial Re-stream,
   Technical Webcast, 24/7 Live Feed, Web Conference, Video, then any other or no type. A Stream matched from YouTube ranks as an Unofficial Webcast.
2. Always last: type Recap, and publisher exactly `The Space Devs` (their post-launch summaries).
3. Within a group: LL2's priority (higher first), then live first, then the earlier start time.

The type order, the sort-last types and publishers, and the priority direction are backend settings.

The phone then puts its own language first: Streams whose `language` is the phone's first language, then
its second, then those with no language, then the rest, keeping the API's order inside each group. The
backend cannot do this, because the copies it serves are shared and the phone's language is never sent to
it. The API's order and fields do not change.

#### References from LL2

The poller attaches the pages LL2 asserts about a Launch and what it involves ([#10](https://github.com/crow50/rocket-junkie/issues/10)).
Each is Asserted by `Launch Library 2`. The LL2 field decides `about` and `kind`:

| `provenance.fields` entry | `about` | `kind` |
| --- | --- | --- |
| `rocket.configuration.info_url`, `rocket.configuration.wiki_url` | `rocket` | `official`, `wikipedia` |
| `pad.wiki_url`, `pad.map_url` | `pad` | `wikipedia`, `map` |
| `launch_service_provider.info_url`, `launch_service_provider.wiki_url` | `agency` | `official`, `wikipedia` |
| `program.info_url`, `program.wiki_url` | `program` | `official`, `wikipedia` |
| `info_urls` | `launch` | `official` |

A page seen in several fields is listed once, and takes `about`, `kind` and `aboutName` from the
first of them in this table. Two URLs are the same page when they differ only in the case of scheme
and host, or a trailing slash. `title` comes from `info_urls`, the only field where LL2 gives one.

Some links are never ingested: anything that is not `https`, social media and video hosts, and
`info_urls` entries whose LL2 type is not allowed (only `Official Page` by default). LL2 gives no
Wikipedia article for the mission itself.

The Launch's `info_urls` arrive only with `detailed` responses
([ADR-0006](adr/0006-stream-details-fetched-at-milestones.md)), so they are listed once the Launch has
had a detailed lookup, the same ones that fetch its Streams. The other fields are read at the `normal`
level the poller uses. Which of them LL2 includes there is not yet confirmed from real responses.

A page is withdrawn when a `detailed` response no longer lists it and includes every field it was
seen in. A `normal` response never withdraws, nor does an absent object. A scrubbed try's References
are never changed.

### Rocket detail

`rocketDetail` is read from Launch Library 2's `detailed` response, which the poller fetches at the
milestones of [ADR-0006](adr/0006-stream-details-fetched-at-milestones.md): LL2's `normal` level gives
the rocket's name and nothing else. So it is `null` until a Launch has had one of those lookups
(about a day before liftoff), and a lighter response never removes it
([ADR-0008](adr/0008-rocket-detail-as-json-with-an-activity.md)). It is Asserted by `Launch Library 2`,
and `provenance` says which retrieval it came from.

| Field | Type | Meaning |
| --- | --- | --- |
| `vehicle` | object or null | The rocket's configuration: `fullName`, `variant`, `reusable`, `lengthM`, `diameterM`, `liftoffMassT` (tonnes), `thrustKn` (kilonewtons), `leoCapacityKg`, `gtoCapacityKg`, `maidenFlight` (a date), and LL2's counts `totalLaunches`, `successfulLaunches`, `failedLaunches`, `attemptedLandings` and `successfulLandings`. Every value is as LL2 gives it, in the unit named, and `null` when LL2 does not give it. |
| `boosters` | array or null | One entry per stage LL2 lists, in its order: a Falcon 9 has one, a Falcon Heavy three. Empty when LL2 lists none, `null` when it has said nothing. |
| `spacecraft` | array or null | The spacecraft stages that have a landing ([#177](https://github.com/crow50/rocket-junkie/issues/177)): Starship's ship (`Ship 43`), or a crewed Dragon's splashdown. Each is `name`, `serialNumber` and a `landing` (the same object as a booster's, below). A spacecraft with no landing is left out. Empty when none lands, `null` when LL2 has said nothing about spacecraft stages (a Falcon 9 with no capsule). The Launch's status does not wait for the landing: Starship's ship lands about 22 hours after liftoff, when the Launch is already Success, so the landing is read from here. |
| `provenance` | object | The retrieval it came from: `class` (always `Asserted`), `agent`, `method` (`rocket-detail`), `retrievedAt` and `sourceUrl`. |

A booster has `type` (`Core`, `Strap-on Booster`, or a name not seen before), `reused`, `flightNumber`
(which flight of this booster the Launch is), `serialNumber`, `previousFlightDate`,
`turnaroundSeconds` (since that flight; `null` when LL2 gives none or a zero duration), its own record (`flights`, `attemptedLandings`,
`successfulLandings`) and a `landing` or `null`. A landing has `attempt` (whether one is planned),
`success` (`null` until LL2 gives an outcome), `description`, `downrangeKm`, and `location` and `type`,
each `{ "name", "abbrev" }` or `null`, with names not seen before passed through as given.

This is the `rocketDetail` of Falcon 9 Block 5 | USSF-491, from a real LL2 response captured on
2026-12-16 (`backend/test/fixtures/ll2/captured/lookup-detailed-rocket-falcon9.json`):

<!-- rocket-detail-example -->
```json
{
  "vehicle": {
    "fullName": "Falcon 9 Block 5",
    "variant": "Block 5",
    "reusable": true,
    "lengthM": 70,
    "diameterM": 3.65,
    "liftoffMassT": 549,
    "thrustKn": 7607,
    "leoCapacityKg": 22800,
    "gtoCapacityKg": 8300,
    "maidenFlight": "2018-05-11",
    "totalLaunches": 656,
    "successfulLaunches": 655,
    "failedLaunches": 1,
    "attemptedLandings": 646,
    "successfulLandings": 641
  },
  "boosters": [
    {
      "type": "Core",
      "reused": true,
      "flightNumber": 19,
      "serialNumber": "B1093",
      "previousFlightDate": "2026-10-31T04:04:34Z",
      "turnaroundSeconds": 4054586,
      "flights": 18,
      "attemptedLandings": 18,
      "successfulLandings": 18,
      "landing": {
        "attempt": true,
        "success": null,
        "description": "The Falcon 9 first stage B1093 will land on ASDS OCISLY after its 19th flight.",
        "downrangeKm": 574,
        "location": {
          "name": "Of Course I Still Love You",
          "abbrev": "OCISLY"
        },
        "latitude": null,
        "longitude": null,
        "type": {
          "name": "Autonomous Spaceport Drone Ship",
          "abbrev": "ASDS"
        },
        "weather": null
      }
    }
  ],
  "spacecraft": null,
  "provenance": {
    "class": "Asserted",
    "agent": {
      "kind": "source",
      "name": "Launch Library 2",
      "version": null
    },
    "method": "rocket-detail",
    "retrievedAt": "2026-12-16T11:53:08.244Z",
    "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/05ffd064-8ad7-417e-a36c-905f046c602f/"
  }
}
```

The `spacecraft` of Starship | Starlink Group 31-3 (Flight 16), from a real LL2 response read on 2026-12-27, after the ship had
landed (`backend/test/fixtures/ll2/captured/rockets/lookup-detailed-rocket-starship-flight16.json`, trimmed to its `rocket`). Before it
landed `success` was `null` and the description said "will attempt":

<!-- spacecraft-example -->
```json
[
  {
    "name": "Ship 43",
    "serialNumber": "S43",
    "landing": {
      "attempt": true,
      "success": true,
      "description": "Ship 43 has returned to its launch site at Starbase.",
      "downrangeKm": 0.0,
      "location": {
        "name": "Orbital Launch Mount B",
        "abbrev": "OLM-B"
      },
      "latitude": 25.996603,
      "longitude": -97.158251,
      "type": {
        "name": "Return to Launch Site",
        "abbrev": "RTLS"
      },
      "weather": null
    }
  }
]
```

### Scrubbed tries

Each try at a launch is its own Launch ([ADR-0003](adr/0003-provenance-first-data-model.md)). LL2 has
no structured scrub data, so the poller infers a scrub when a held Launch's Target time moves well
past its window after the try was under way (#6). The scrubbed try is then frozen: it keeps its
last `status` and `targetTime` as LL2 gave them, and `scrub` explains the inference. The next try
is a new Launch whose `previousLaunchId` names the scrubbed one, and whose own `nextLaunchId` is
`null` until it is scrubbed in turn. Chains can be of any length.

`GET /launches` lists only the latest try for each LL2 record. A scrubbed try whose next try is not
yet known (LL2 moved it coarser than Month or beyond the window) stays listed, with `scrub` set and
`nextLaunchId` null, until LL2 offers a target the poller keeps. Earlier tries remain readable
through `GET /launches/:id`.

`scrub` is `{ "evidence", "provenance" }`. For example:

```json
{
  "evidence": "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
  "provenance": {
    "class": "Derived",
    "agent": { "kind": "rule", "name": "scrub-inference", "version": "1" },
    "method": "target-time-moved",
    "retrievedAt": "2026-12-05T07:30:00.000Z",
    "sourceUrl": "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/"
  }
}
```

`evidence` is human-readable text for the "Why am I seeing this?" sheet. Its wording may change
between rule versions, so show it as is; do not parse it. The `provenance` is always `Derived`: the
scrub is inferred by us and must be labelled so. `retrievedAt` and `sourceUrl` identify the LL2
response that showed the move.

### Timeline

`timeline` ([#107](https://github.com/crow50/rocket-junkie/issues/107)) is the Launch's **planned** steps as Launch Library 2 lists them in its `detailed` response, from before liftoff to after it. It is on the Launch's own page only, never in `GET /launches`, which is already large. It comes with the lookups of [ADR-0006](adr/0006-stream-details-fetched-at-milestones.md), so it is `null` until the Launch has had one that shows a timeline, and a response that has no timeline never removes it. When LL2 lists no steps (Electron's lookup) `steps` is an empty list. A scrubbed try keeps the timeline it had. It is a plan, not a report of what happened.

| Field | Type | Meaning |
| --- | --- | --- |
| `steps` | array | In LL2's order. A step can repeat (Falcon 9 lists "Fairing Separation" twice, three seconds apart); they are kept as given. |
| `provenance` | object | The retrieval it came from: `class` (always `Asserted`), `agent`, `method` (`timeline`), `retrievedAt` and `sourceUrl`. |

A step has `offsetSeconds` (whole seconds from liftoff, **negative before it**: -2280 is T minus 38 minutes), `name` (LL2's abbreviation, such as "Max-Q" or "Stage 1 Landing"; names not seen before are passed through) and `description`
(`null` when LL2 gives none). A step whose time or name cannot be read is left out. The clock time of a step is the Launch's `targetTime` plus its offset, worked out by the client, so it moves when the Target time does; a client shows
offsets only when the Target time is `dateTbd` or `timeTbd`.

This is the first step of Falcon 9 Block 5 | USSF-494, from a real LL2 response captured on 2026-12-19 (`backend/test/fixtures/ll2/captured/lookup-detailed-0825dab9-0f0f-4855-818e-3e88038d5799.json`, 19 steps, the last at T plus 8 minutes 23 seconds):

<!-- timeline-example -->
```json
{
  "offsetSeconds": -2280,
  "name": "GO for Prop Load",
  "description": "Launch director verifies go for propellant load"
}
```

### Images from NASA

`images` ([#31](https://github.com/crow50/rocket-junkie/issues/31)) holds pictures from [NASA's image and video library](https://images.nasa.gov)
that a rule of ours matched to the Launch or Event, newest first, at most 12. It is on the Launch's and the Event's own page only, never in
`GET /launches` or `GET /events`. We keep metadata, never the files: the phone loads a picture straight from NASA's storage, so NASA sees its
address. NASA asks that its images be credited to NASA and that no endorsement be implied, so a client shows `credit` with each picture, links it
to `libraryUrl`, and says that NASA does not endorse Rocket Junkie.

<!-- images-example -->
```json
{
  "id": "KSC-20260929-PH-JLS01_0211",
  "title": "Crew-13 Mission Flag Raising",
  "date": "2026-09-29T00:00:00.000Z",
  "credit": "NASA/Jonathan Shaban",
  "thumbnailUrl": "https://images-assets.nasa.gov/image/KSC-20260929-PH-JLS01_0211/KSC-20260929-PH-JLS01_0211~thumb.jpg",
  "imageUrl": "https://images-assets.nasa.gov/image/KSC-20260929-PH-JLS01_0211/KSC-20260929-PH-JLS01_0211~large.jpg",
  "width": 1920,
  "height": 1280,
  "libraryUrl": "https://images.nasa.gov/details/KSC-20260929-PH-JLS01_0211",
  "provenance": {
    "class": "Derived",
    "agent": { "kind": "rule", "name": "nasa-image-match", "version": "1" },
    "method": "keyword+window+credit+image",
    "retrievedAt": "2026-09-21T15:10:00.000Z",
    "sourceUrl": "https://images-api.nasa.gov/search?q=Crew-13&media_type=image&page_size=100&year_start=2026&year_end=2026",
    "inputs": {
      "keyword": "Crew-13",
      "name": "Crew-13",
      "nameForm": "mission-name",
      "windowStart": "2026-08-02T15:10:00.000Z",
      "windowEnd": "2026-10-15T15:10:00.000Z",
      "anchor": "2026-10-01T15:10:00.000Z",
      "credit": "NASA/Jonathan Shaban"
    }
  }
}
```

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | The library's own id for the picture. Unique within a page. |
| `title`, `date` | string | As the library gives them. `date` is the library's `date_created`, ISO 8601 UTC. |
| `credit` | string | The photographer as the library gives it. It always starts with `NASA`. A client writes it as "Image: " and the credit. |
| `thumbnailUrl`, `imageUrl` | string | https addresses on NASA's storage: the library's preview, and its largest size up to 2048 wide (never the original, which can be 20 MB). |
| `width`, `height` | integer or null | Of `imageUrl`, when the library says. |
| `libraryUrl` | string | The picture's page in NASA's library. |
| `provenance` | object | Always `Derived`: the agent is the rule `nasa-image-match`, `method` is `keyword+window+credit+image`, `retrievedAt` moves only when what is stored changes, and `sourceUrl` is the library search that returned it. `inputs` names what matched: `keyword` (the library's), `name` (the name or form of it it equalled) and `nameForm`, the window the date fell in and the `anchor` it was taken around (the Launch's Target time or the Event's date), and the `credit`. A client says the match is ours: it is not NASA's statement that the picture belongs to this mission. |

The rule attaches a picture only if all four hold. **1.** A keyword of the picture equals a name, after normalising both sides (lower case, with
spaces, hyphens and punctuation removed). For a Launch the name is its mission name, in full, with a trailing parenthesis removed, and as the text
inside a parenthesis; for an Event, its own name and the mission names of the Launches it is about (`nameForm` says which). **2.** The picture's date is
from 60 days before to 14 days after the Launch's Target time or the Event's date. **3.** The photographer's credit starts with `NASA`: a picture credited
to anyone else (for example SpaceX), or to no one, is left out. **4.** It is an image: video and audio are not attached. Only NASA's missions have
pictures, so most Launches and Events have an empty `images`.

### Provenance summary

| Field | Type | Meaning |
| --- | --- | --- |
| `class` | string | `Asserted` (a source stated it) or `Derived` (a rule of ours concluded it; always label it as matched or inferred by us). `Unverified` is never returned. |
| `agent.kind` | string | `source` or `rule`. |
| `agent.name` | string | The source (for example `Launch Library 2`) or the rule (for example `stream-match`). |
| `agent.version` | string or null | The rule's version; `null` for a source. |
| `method` | string | How it was obtained: for a Launch, the poll that last changed it (`ll2-sweep`, `ll2-incremental` or `ll2-lookup`); for an attachment, how it was attached. |
| `retrievedAt` | string | When, ISO 8601 UTC. For a Launch: when the poll that last changed it received LL2's response. |
| `sourceUrl` | string or null | The source's page or API URL for it, if there is one. |

## `GET /events`

Events ([#28](https://github.com/crow50/rocket-junkie/issues/28); spacewalks, dockings, landings and the other watchable
things that are not a liftoff) from Launch Library 2's `events` feed, in tables of their own
([ADR-0011](adr/0011-events-have-their-own-tables-with-inline-provenance.md)). `GET /events` answers
`{ "dataAsOf": ..., "events": [...] }`, each Event with the same fields as `GET /events/:id`, in date order then id. It lists the
Events held as inside the window, and an Event that has taken place stays until its date, its duration and a day
(`EVENTS_RECENT_HOURS`, default 24) have passed. The caching, the `304` and the refusal of other methods and any query
string are the same as for Launches.

## `GET /events/:id`

`{ "dataAsOf": ..., "event": {...} }` for the Event with our own `id` (a positive integer in canonical form), or `404`. It serves any
Event we hold, including one the list no longer shows. This is the Event with id `1` of the real LL2 capture of 21 December
2026 (`backend/test/fixtures/ll2/captured/events/`), with its `launchIds` pointing at Launch 1 of the synthetic Launch
fixtures so the link shows:

<!-- events-example: GET /events/1 -->
```json
{
  "id": "1",
  "name": "Crew-13 Crew Dragon Relocation",
  "type": {
    "id": "25",
    "name": "Spacecraft Relocation"
  },
  "group": "always",
  "date": "2026-12-21T11:20:00Z",
  "datePrecision": "Minute",
  "dateTbd": false,
  "timeTbd": false,
  "durationSeconds": 4995,
  "location": "International Space Station",
  "description": "The Crew-13 Dragon spacecraft will be moved from the forward port of Harmony/PMA-2 to the zenith port of Harmony module/PMA-3, to clear the Harmony module’s forward port for upcoming spacecraft operations with Starliner-1.",
  "webcastLive": false,
  "lastUpdated": "2026-12-21T12:31:21Z",
  "launchIds": [
    "1"
  ],
  "streams": [
    {
      "id": "2",
      "url": "https://plus.nasa.gov/scheduled-video/nasas-spacex-crew-13-dragon-spacecraft-port-relocation/",
      "title": "NASA’s SpaceX Crew-13 Dragon Spacecraft Port Relocation",
      "publisher": "NASA",
      "ll2Type": {
        "id": "1",
        "name": "Official Webcast"
      },
      "language": "English",
      "playbackKind": "open_link",
      "hidden": false,
      "hiddenReason": null,
      "live": false,
      "startTime": "2026-12-21T11:00:00Z",
      "endTime": "2026-12-21T12:22:00Z",
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "vid_urls",
        "retrievedAt": "2026-12-21T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/events/upcoming/"
      }
    },
    {
      "id": "1",
      "url": "https://www.youtube.com/watch?v=R19FrlmQu7I",
      "title": "NASA’s SpaceX Crew-13 Dragon Spacecraft Port Relocation",
      "publisher": "NASA",
      "ll2Type": {
        "id": "1",
        "name": "Official Webcast"
      },
      "language": "English",
      "playbackKind": "youtube",
      "hidden": false,
      "hiddenReason": null,
      "live": false,
      "startTime": "2026-12-21T10:59:18Z",
      "endTime": "2026-12-21T12:22:33Z",
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "vid_urls",
        "retrievedAt": "2026-12-21T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/events/upcoming/"
      }
    }
  ],
  "references": [
    {
      "id": "1",
      "url": "https://www.nasa.gov/news-release/nasa-sets-coverage-for-crew-13-dragon-space-station-relocation/",
      "title": "Sets Coverage for Crew-13 Dragon Space Station Relocation",
      "typeName": "Official Press Kit",
      "provenance": {
        "class": "Asserted",
        "agent": {
          "kind": "source",
          "name": "Launch Library 2",
          "version": null
        },
        "method": "info_urls",
        "retrievedAt": "2026-12-21T12:00:00.000Z",
        "sourceUrl": "https://ll.thespacedevs.com/2.3.0/events/upcoming/"
      }
    }
  ],
  "images": [],
  "provenance": {
    "class": "Asserted",
    "agent": {
      "kind": "source",
      "name": "Launch Library 2",
      "version": null
    },
    "method": "events",
    "retrievedAt": "2026-12-21T12:00:00.000Z",
    "sourceUrl": "https://ll.thespacedevs.com/2.3.0/events/upcoming/"
  }
}
```

## The Event object

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | Our id for the Event. Use it as an opaque string. |
| `name` | string | |
| `type` | object or null | LL2's type as given, `{ "id", "name" }`, for example `Docking` or `EVA`. Names not seen before pass through. |
| `group` | string | Which of the list's views it belongs in, from one tested table in the Worker so the rules change without an app release: `always` (EVA, Docking, Undocking, Berthing, Capture, Release, Landing, Relocation, Splashdown), `with-stream` (Flyby, Static Fire, Rollout, Orbital Insertion, Change of Command, Spacecraft Event, and any type not seen before: list it only when it has a Stream that is not hidden) or `press` (a Press Event: never in the default view). |
| `date`, `datePrecision` | string or null | The date and LL2's precision as given. The Worker keeps only Month or finer dates inside the window; Quarter, Half and Year placeholders are not kept. |
| `dateTbd`, `timeTbd` | boolean | As for Launches: Date TBD (no usable day) and Time TBD (the day, not the hour). No countdown for either. |
| `durationSeconds` | integer or null | From LL2's ISO 8601 `duration`, for example `PT1H23M15S` is 4995. |
| `location`, `description` | string or null | |
| `webcastLive` | boolean or null | LL2 says the Event's webcast is on. A Stream is `live` only while this is true. |
| `lastUpdated` | string or null | LL2's own last-updated time. |
| `launchIds` | array of string | The ids of the Launches LL2 says it is about, as far as we hold them (the live try of each). Empty if none. Only a detailed response says; a normal-level one never removes a link. |
| `streams` | array | The Event's Streams, in the same shape and ranking as a Launch's (hidden ones included, with `hidden`), and without the withdrawn. Empty if none. Streams often appear only shortly before the Event. |
| `references` | array | Pages from LL2's `info_urls`: `id`, `url`, `title`, `typeName` (LL2's type for the page) and `provenance`. Listed by the Launch rules: https only, never a social media or video host, and only of the types in `LL2_REFERENCE_LINK_TYPES` (`Official Page`) and, for Events, `Official Press Kit`. A page with no type, or a type not on the list, is not listed and is counted, so the owner can add a type to the setting. |
| `images` | array | Only in `GET /events/:id`, not in the list: pictures from NASA's image library that matched the Event, as for a Launch (see [Images from NASA](#images-from-nasa)). Empty if none. |
| `provenance` | object | Always Asserted, by Launch Library 2: `method` `events`, `retrievedAt` is when the stored facts were last retrieved (it moves only when they change) and `sourceUrl`. |

A Stream withdrawn by a detailed response that no longer lists it is not served. A response without a list withdraws nothing.

## How the examples are made

The examples above come from the hand-built LL2 fixtures in
[`backend/test/fixtures/ll2/`](../backend/test/fixtures/ll2/). Launches 1, 2 and 8 of
`upcoming-normal.json` are polled at `2026-12-10T12:00:00Z`. Launch 1's pad is given a
`wiki_url` and a `map_url`, which the poller ingests as two References, and Launch 1 gets one
Derived Stream.
`backend/test/api-contract.test.ts` makes the same requests and fails if a response differs from
the example in this file. So if the contract changes, this document must change with it.
