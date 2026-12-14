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
| `references-spacex-detailed.json` | References (#10): Launch 40, a SpaceX Launch in the `detailed` shape with every field References come from: `info_urls` (an official page listed twice, the program's page, and Wikipedia and X entries whose types are not allowed), the rocket's and agency's links, the pad's Wikipedia page and map, and a program. |
| `references-other-normal.json` | References (#10): Launch 41, a Rocket Lab Launch in the `normal` shape, where only the pad carries links. |

Scrub inference (#6) uses synthetic *sequences* rather than files: `test/scrub-poller.test.ts` and
the "Scrubbed tries" tests in `test/read-api.test.ts` take Launch 1 of `upcoming-normal.json` and
override its target time, window, precision and status for each poll. They are labelled synthetic in
those files. There is no recorded LL2 history of a real scrub yet.

## `captured/`: the owner's real responses

These capture steps are for the owner. Run them from your own machine, not from a Cloudflare
Worker or a shared environment: the free limit is 15 calls an hour per IP. They make three calls.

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
