# Launch list fixtures

The Android UI and logic tests run against these files and never touch the network.

**Every file here is synthetic**: built by hand from the contract in `docs/api.md`, not captured
from the backend or from Launch Library 2. Each carries a top-level `"_synthetic"` note, which the
parser ignores like any unknown field. There are no real captures yet; when the owner records one
(see `backend/test/fixtures/ll2/README.md`), put it in a `real/` folder next to this one so a
reader can tell the two apart.

The tests use a clock of `2026-12-14T12:00:00Z`.

| File | What it covers |
| --- | --- |
| `launches-synthetic.json` | Every case on the list screen, `dataAsOf` 12 minutes before the clock. See the table below. |
| `launches-with-server-time.json` | The same list with `serverTime` in the body, which the merged API does not serve yet. |
| `launches-before-first-poll.json` | `dataAsOf` is `null` and there are no Launches. |
| `launches-empty.json` | The backend has polled and nothing is upcoming. |
| `launches-live-strip.json` | The "Live now / Next up" strip: see the table below. |

| Launch | Case |
| --- | --- |
| 1 | Hour precision, Go: Next up with a countdown |
| 2 | Minute precision, On Hold: target time and "On hold", no countdown |
| 3, 4, 5 | Day, Morning and Afternoon precision: Next up, "time TBD", no countdown |
| 6 | Month precision: Date TBD, "NET March 2027" |
| 7 | An unrecognised precision: Date TBD |
| 8 | In flight: status only |
| 9, 10 | A recent success and failure |
| 11, 12 | A Scrubbed try (it has a `scrub`) and its next try |
| 13 | A status we have not seen: the raw name is shown, with a countdown |
| 14 | Target time and window passed, no `overdue` flag: the phone derives it |
| 15 | Target time passed, with `state` and `overdue: true` as the brief says the API will serve them |
| 16 | Target 30 minutes ahead: becomes "Awaiting update" if the phone's clock passes it before a refresh |
| 17 | A success older than the recent period: not listed |

`launches-live-strip.json` (clock `2026-12-14T12:00:00Z`):

| Launch | Case |
| --- | --- |
| 1 | Go, a live `youtube` Stream (and a hidden live one): live |
| 2 | A Stream that is not live |
| 3 | A live Stream of kind `open_link`: never live |
| 4 | Its only live Stream is hidden: never live |
| 5, 6, 7 | Go, no Streams: Next up, after the first three are taken |
| 8, 9 | Time TBD and Date TBD: never in the strip |
| 10 | In flight, a live Derived Stream, earlier than 1: live, first |

# Launch page fixtures

Bodies of `GET /launches/:id`, also **synthetic**, with `dataAsOf` 5 minutes before the clock. Their
ids match Launches in `launches-synthetic.json`, so a row in the list opens its page.

| File | Launch | Case |
| --- | --- | --- |
| `launch-detail-normal.json` | 1 | Mission summary, Streams (one hidden, one Derived) and References |
| `launch-detail-nasa.json` | 1 | The same Launch with two pictures from NASA's library in `images` (#31): real library items, credited `NASA/Jonathan Shaban` and `NASA/Kim Shiflett` |
| `launch-detail-timeline.json` | 1 | The same Launch with a planned timeline (#107): the 38 steps of the real capture of Starship Flight 16, from T-50m to T+22h32m9s, 21 of them in the first view (T-1h to T+15m). Hour precision, 15:00 UTC |
| `launch-detail-two-youtube.json` | 1 | As `normal`, but Streams 1 (live) and 3 are both YouTube videos |
| `launch-detail-rocket.json` | 1 | As `normal`, with a `rocketDetail`: the real Falcon 9 vehicle, a reused booster (B1093, 19th flight) and its planned drone ship landing |
| `launch-detail-time-tbd.json` | 3 | Time TBD: no countdown |
| `launch-detail-date-tbd.json` | 6 | Date TBD: no countdown |
| `launch-detail-scrubbed.json` | 11 | A Scrubbed try; its next try is 12 |
| `launch-detail-retry.json` | 12 | The try after the scrub of 11 |
| `launch-detail-scrubbed-no-next.json` | 18 | A Scrubbed try with no next try yet (not in the list fixture) |
