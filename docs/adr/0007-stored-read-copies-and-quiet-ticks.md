# The read API serves stored copies, and a quiet tick stops after one row

This refines ADR-0002 and ADR-0005. On the free plan Cloudflare D1 limits the rows a Worker reads and writes, and we reached the limit. Two things were spending rows without learning anything. The cron runs a tick every minute and each tick read the poll state, the call log, every upcoming Launch and every Stream lookup to find that nothing was due (about 104 rows read and 5 written per tick, measured with three synthetic Launches; more Launches mean more rows), and every `GET /launches` rebuilt its whole body from D1 even when the answer was a `304`.

**Reads.** The body of each read route is a function of the stored data, the poller's freshness time (`dataAsOf`) and the deploy's settings. The body without `dataAsOf` is stored in `read_cache`, one row per route (a Launch's page is its own route). `read_state` holds one `version`, raised by triggers on every table the API reads, and `data_as_of`, which a trigger copies from `poll_state`. The ETag is a hash of the route, the version, the settings and `dataAsOf`, so it needs no body: a request that holds the current ETag gets `304` after reading one row, any other request reads two rows (`read_state` and its stored copy), and only the first request after a change rebuilds. A poll that finds LL2 unchanged writes nothing the API reads, so it moves `dataAsOf` and the ETag and nothing else, and no copy is rebuilt.

**Ticks.** A tick that does work stores `next_due_at`: the earliest time `planTick`, the rules a tick plans by, would plan anything, on the state the tick leaves, from the cadence, the hot lead, the Stream milestones, a backoff and the budget window. A tick before that time reads that one row and stops, with no lease. A test checks that, over three hours of minute ticks, the fast path makes exactly the LL2 calls that planning in full every minute makes.

## Considered Options

- **The Workers Cache API for the read copies.** Free and not billed to D1, but it is per data centre, so every data centre rebuilds once per change, and Cloudflare documents that it does not store on `workers.dev`. A copy in D1 is one row read wherever the request lands.
- **KV for the read copies.** Fine for reads, but the free plan allows 1,000 writes a day, which a hot launch day with per-Launch copies would exceed.
- **An explicit version bump from each write path.** Cheaper per write than a trigger, but a new write path that forgets it serves stale data, and there are a dozen write functions. Triggers cannot be forgotten; the cost is one extra row written per changed row.
- **`dataAsOf` outside the ETag (a header on a `304`).** It would let the ETag stay put through polls that change nothing, but it changes what every client must read from a `304`. Left to #47.
- **Durable Objects with alarms, in place of the cron and the lease.** The next step if rows are still too many: a Durable Object is single-threaded, so the lease goes, and an alarm set to `next_due_at` replaces the every-minute cron. It needs a new binding, a migration and a deploy we cannot check from here, so the D1-only fast path comes first and has the same effect on the ticks that find nothing.

## Consequences

- A new table the read API reads must get the triggers of migration 0007, or its changes will not reach clients until something else changes.
- A write to a table the API reads that changes nothing the API shows still raises the version, so the copy is rebuilt once. That is harmless; leaving a table out of the triggers is not.
- A changed setting (a poll interval) takes effect when the stored `next_due_at` is reached, up to one idle interval later. Deleting the `next_due_at` row from `poll_state` makes the next tick plan in full.
- The poller's tick logs `d1`, and the request log says `d1` for any route that reads D1: queries, rows read and rows written, as numbers only.
- `next_due_at` is a saving, not a promise: if storing it fails, the next tick plans in full, as every tick used to. A tick that has already used so many D1 queries that storing it (6 queries, plus the lease release) would pass the Free plan's 50 per invocation leaves it out. Ticks that ingest a whole window can pass 50 on their own (see the backend README); that is not new.
- A request for a Launch that does not exist is a `404` whatever `If-None-Match` says, including `*`.
