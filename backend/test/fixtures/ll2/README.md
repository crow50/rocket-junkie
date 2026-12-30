# Launch Library 2 fixtures

Tests never call LL2. They run against the JSON files here, served by a fake LL2 in
`test/ll2-poller.test.ts`.

## `synthetic/`: built by hand, not captured

The agent that wrote the poller (#4) could not reach LL2, so these files were built from LL2
2.3.0's documented response shapes: `normal`, except where the table says `detailed`. Each file carries a top-level `"_synthetic"` note, and
a test checks that it is there. Launch ids are `00000000-0000-4000-8000-0000000000NN`. The tests
use a clock of `2026-12-10T12:00:00Z`, so the 90-day window ends `2027-03-10T12:00:00Z`.

| File | What it covers |
| --- | --- |
| `upcoming-normal.json` | Launches 1 to 10 cover all nine known statuses and one unseen status (`99`). Launches 20 to 22 have Year, Quarter and Half precision with placeholder dates inside the window. Launch 23 has an invented, unrecognised precision ("Sometime Soon"). Launch 30 is malformed. |
| `upcoming-normal-changed.json` | An incremental response. Launch 1 is delayed a day and its status changes. Launch 5 is unchanged. Launch 2 becomes Year precision. |
| `sweep-page-1.json`, `sweep-page-2.json` | A two-page sweep without Launches 3, 4 and 9. |
| `lookup-ended.json` | A lookup by id: Launch 3 has ended (Launch Successful, past its target time). |
| `lookup-outside-window.json` | A lookup by id: Launch 4 has moved beyond the window. |
| `lookup-not-found.json` | A lookup by id: Launch 9 is gone (LL2 answers 404). |
| `lookup-detailed-streams.json` | A `detailed` lookup of Launch 1 (#7): four distinct stream URLs of three types, one listed twice, one published by The Space Devs, with `webcast_live` true. Listed in an order unlike the ranked one. |
| `lookup-detailed-x-only.json` | A `detailed` lookup of a Falcon 9 with only an X webcast. |
| `lookup-detailed-nasa.json` | A `detailed` lookup with a NASA YouTube stream and a `plus.nasa.gov` stream. |
| `references-spacex-detailed.json` | References (#10): Launch 40, a SpaceX Launch in the `detailed` shape with every field References come from: `info_urls` (an official page listed twice, the program's page, and Wikipedia and X entries whose types are not allowed), the rocket's and agency's links, the pad's Wikipedia page and map, and a program. |
| `references-other-normal.json` | References (#10): Launch 41, a Rocket Lab Launch in the `normal` shape, where only the pad carries links. |

The stream URLs, video ids, publishers and priorities in the `lookup-detailed-*` files are made up. The type
names and field names follow the #7 brief and LL2's documented shape, and none of them is confirmed.

Scrub inference (#6) uses synthetic *sequences* rather than files: `test/scrub-poller.test.ts` and
the "Scrubbed tries" tests in `test/read-api.test.ts` take Launch 1 of `upcoming-normal.json` and
override its target time, window, precision and status for each poll. They are labelled synthetic in
those files. There is no recorded LL2 history of a real scrub yet.

Stream lookups and updates (#7) are sequences too: `test/support/fake-ll2.ts` builds synthetic
records from Launch 1 and serves whatever a test says LL2 currently holds.

## `captured/`: the owner's real responses

| File | What it covers |
| --- | --- |
| `upcoming-normal.json` | A real `normal` upcoming sample captured 2026-12-19 with the sweep request (37 Launches up to 90 days ahead). Statuses seen: Go for Launch, Launch Successful, To Be Confirmed, To Be Determined. Precisions seen: Second, Minute, Hour, Day, Month, Quarter 1, Quarter 4, Year. |
| `upcoming-normal-changed-since.json` | The same request with `last_updated__gte` six hours back (#4). It returned 3 of the 37, every one updated after the cutoff, so the filter **is** honoured at `normal` detail. |
| `lookup-detailed-9b9db235-8ffb-4569-b09b-0e852ad231a0.json` | A real `detailed` lookup of Falcon 9 Block 5 \| Amazon Leo (LF-04), captured 2026-12-19 after it flew (#10). Untrimmed. It has `info_urls`, the rocket, pad, agency and program links, and 3 stream entries (X, Spaceflight Now, and The Space Devs' post-launch video, which is #7's third case). `test/references.test.ts` runs it through the poller. Note: LL2 has this program's `info_url` and `wiki_url` the wrong way round. |
| `lookup-detailed-0825dab9-0f0f-4855-818e-3e88038d5799.json` | A real `detailed` lookup of Falcon 9 Block 5 \| USSF-494 (#7), captured 2026-12-19 nine days before liftoff: SpaceX with only an X webcast. |
| `lookup-detailed-22e117bf-041c-49d5-9d09-7b180036e143.json` | A real `detailed` lookup of Ariane 62 \| Metop-SG B1 (#7): three Official Webcasts (Arianespace in English and French, and ESA) with priorities 10, 11 and 12. |
| `lookup-detailed-82873f6f-dc68-46bd-a3cb-456a3871ed27.json` | A real `detailed` lookup of Starship \| Starlink Group 31-3 (#7): an NASASpaceflight webcast and a SPACE AFFAIRS re-stream, and no X stream. |
| `events/events-upcoming-detailed.json` | A real `events/upcoming` response at `detailed` level, captured 2026-12-21 (#28): 25 upcoming Events, 24 with a related Launch, 13 Flybys, two with streams, and placeholder dates (Year, Quarter 1, Month). It sits in its own folder because it holds Events, not Launches, so the Launch-shape tests do not read it. |
| `events/events-previous-normal.json` | A real `events/previous` response at `normal` level, captured 2026-12-21 and trimmed to 18 of the 40 events: one of each of the 14 types seen and others with streams. Streams are YouTube and plus.nasa.gov, from NASA. |
| `lookup-by-id.json` | A real `normal` lookup by id of the first Launch in the sample (Falcon 9 Block 5 \| Amazon Leo (LF-04)). |
| `lookup-detailed-rocket-falcon9.json` | A real `detailed` lookup of Falcon 9 Block 5 \| USSF-491, captured 2026-12-16 with one anonymous call from the owner's machine and then trimmed (images, long descriptions, families, manufacturer, program, payloads, timeline, updates and the stream and info lists removed). It has the rocket's configuration and a reused booster (B1093, 19th flight) with a planned drone ship landing (#60). |
| `rockets/lookup-detailed-rocket-starship-flight16.json` | A real `detailed` lookup of Starship \| Starlink Group 31-3 (Flight 16), read 2026-12-27 after Ship 43 landed and trimmed to its `rocket` (#177). It sits in `rockets/` because it omits the Launch envelope (`status`, `net`, `net_precision`), so the full-Launch shape tests do not read it; `test/ll2-fixtures.test.ts` checks it with `rocketDetailOf`. |

These capture steps are for the owner. Run them from your own machine, not from a Cloudflare
Worker or a shared environment: the free limit is 15 calls an hour per IP. The block below makes
three calls; the one for [streams](#streams-7) makes one per launch.

```bash
cd backend/test/fixtures/ll2/captured
UA="RocketJunkie/dev (https://YOUR-CONTACT-URL)"   # the same contact URL you set as CONTACT_URL
BASE="https://ll.thespacedevs.com/2.3.0"
END=$(date -u -d '+90 days' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v+90d +%Y-%m-%dT%H:%M:%SZ)
SINCE=$(date -u -d '-6 hours' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-6H +%Y-%m-%dT%H:%M:%SZ)

# 1. A normal-detail upcoming sample: the same request a sweep makes.
curl -sS -A "$UA" "$BASE/launches/upcoming/?mode=normal&limit=100&ordering=net&net__lte=$END" \
  -o upcoming-normal.json

# 2. The same with the changed-since filter: the request an incremental poll makes.
#    This checks that last_updated__gte works at normal detail, which ADR-0005 has not verified.
curl -sS -A "$UA" "$BASE/launches/upcoming/?mode=normal&limit=100&ordering=net&net__lte=$END&last_updated__gte=$SINCE" \
  -o upcoming-normal-changed-since.json

# 3. One lookup by id.
ID=$(python3 -c 'import json;print(json.load(open("upcoming-normal.json"))["results"][0]["id"])')
curl -sS -A "$UA" "$BASE/launches/$ID/?mode=normal" -o lookup-by-id.json
```

Before you commit the files, check them:

- Each file should be JSON, not an error page. A throttled request returns `{"detail": "Request was throttled..."}`.
- Response 2 should hold fewer launches than response 1, and only ones whose `last_updated` is after `$SINCE`.
  If it holds every launch, the filter is ignored at `normal` detail. Raise an issue in that case.

Then run `npm test`. `test/ll2-fixtures.test.ts` checks every launch object in `captured/`. It fails
if one does not pass shape validation, or if its precision name is not listed in
`src/ll2/precision.ts`. If a precision name is new, add it to `precision.ts`.

### Streams (#7)

The ranking, hiding and playback rules rest on facts that have only partly been verified. Capture a
`detailed` lookup for each of these, taking the ids from `upcoming-normal.json` or from LL2's site:

- a launch with several streams
- a SpaceX launch whose only stream is on X
- a launch after liftoff that has a post-launch summary video

```bash
for ID in <id-1> <id-2> <id-3>; do
  curl -sS -A "$UA" "$BASE/launches/$ID/?mode=detailed" -o "lookup-detailed-$ID.json"
done
```

Then check:

- **Type names.** `npm test` fails if a capture holds a type name that is in neither
  `LL2_STREAM_TYPE_ORDER` nor `LL2_STREAM_LAST_TYPES`.
- **Priority direction.** Is the stream you would call the main one the higher number or the lower?
  If lower, set `LL2_STREAM_PRIORITY` to `lower-first`.
- **URL shapes.** Any YouTube URL that is not `watch?v=`, `youtu.be/`, `/live/` or `/embed/` is
  treated as a plain link.
- **The Space Devs' publisher string.** It must equal `LL2_STREAM_LAST_PUBLISHERS` exactly.
- **`webcast_live`.** A lookup is triggered when this flag changes in a regular poll. While a launch
  is webcasting, check that the changed-since request (capture 2 above) returns it.
