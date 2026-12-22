# Metrics: counts of what the Worker did

The Worker counts three things in Cloudflare Workers Analytics Engine: calls to Launch Library 2, push
messages, and unexpected errors. It is for answering "how many, and did something start failing" from the owner's
Cloudflare account. It is not a log (the [logging policy](security.md#logging-policy) is unchanged), it holds no
data about any client, and the app never reads it.

Code: [`backend/src/metrics.ts`](../backend/src/metrics.ts). Tests: `backend/test/metrics.test.ts`.

## Free plan limits (checked 2026-12-19, [Cloudflare docs](https://developers.cloudflare.com/analytics/analytics-engine/pricing/))

| Limit | Workers Free |
|---|---|
| Data points written | 100,000 a day |
| Read queries (SQL API) | 10,000 a day |
| Retention | 3 months |
| Per data point | 20 blobs, 20 doubles, 1 index (96 bytes), 16 KB of blobs |
| Per invocation | 250 data points |

Cloudflare does not bill for Analytics Engine today. Our use is far below the limits: the poller is held to
`LL2_CALLS_PER_HOUR` (15), so a day is about 360 call points, plus at most two push points a tick that sends
anything, plus errors. Nothing is written for a request that succeeds.

## Provenance (W3C PROV-DM)

The stored records stay the source of truth: D1's call log (`poll_call`) and the `prov_*` tables
([ADR-0003](adr/0003-provenance-first-data-model.md)). A metric is a projection of them, not a second write
path, and no PROV document is built or serialised here (the standard forbids hand-written serialisers, and
nothing needs one). A data point is one counted **Activity**:

| Column | PROV-DM term | Value |
|---|---|---|
| `index1` | `prov:type` of the Activity | `rj:Ll2Call`, `rj:PushSend` or `rj:Error` |
| `blob1` | Agent, `wasAssociatedWith` | `rocket-junkie-backend@<commit SHA>` (`dev` locally) |
| `blob2` | what the Activity `used` | a fixed kind: below, never a path, id, topic or URL |
| `blob3` | outcome | an HTTP status, `network`, `sent`, `failed`, or an error's class name |
| `double1` | count | how many times it happened; sum it |

The `rj:` prefix is this repository's namespace. Keep ids and kinds stable, and add a new `prov:type` to
`ACTIVITY` in `metrics.ts` and to the table below in the same change.

| `prov:type` | `used` | `outcome` | Counted when |
|---|---|---|---|
| `rj:Ll2Call` | `incremental`, `sweep` or `lookup` | the status LL2 answered (`200`, `404`, `429`, `503`, ...) or `network` | every request to LL2, including refused ones, as the call log does |
| `rj:PushSend` | `launch-change` | `sent` or `failed` | once per tick that sent something; `double1` is how many messages |
| `rj:PushSend` | `change:<kind>`: `change:target-time`, `change:status`, `change:scrub`, `change:stream-live` or `change:stream-ended` | `sent` or `failed` | the same messages by what they were about; a message with several kinds counts once under each, so never add these to `launch-change` |
| `rj:Error` | the route pattern (`/launches/:id`) or `scheduled` | the error's class (`TypeError`, ...) | a request that failed with a 500, or a cron run that threw |

Nothing else is recorded: no IP, user agent, query string, raw path, body, token, topic, device or error
message. Test: "counts an unexpected error by route and class, without anything the request carried".
Recording never waits and never throws; without the `METRICS` binding nothing is counted.

## Where it lives

`wrangler.jsonc` binds `METRICS` to the dataset `rocket_junkie_activity` (previews: `rocket_junkie_activity_preview`).
The dataset is created by the first write; nothing to set up. Metrics start flowing at the next deploy.

## Reading it

Needs an API token with **Account Analytics: Read** (dashboard, My Profile, API Tokens; the `wrangler login` token
does not have it) and the account id. Each query is one read; the free plan allows 10,000 a day.

```bash
curl -s "https://api.cloudflare.com/client/v4/accounts/$ACCOUNT_ID/analytics_engine/sql" \
  -H "Authorization: Bearer $ANALYTICS_TOKEN" --data "
SELECT index1 AS activity, blob2 AS used, blob3 AS outcome, SUM(_sample_interval * double1) AS n
FROM rocket_junkie_activity
WHERE timestamp > NOW() - INTERVAL '1' DAY
GROUP BY activity, used, outcome ORDER BY n DESC"
```

Always `SUM(_sample_interval * double1)`, not `COUNT()`: Analytics Engine may sample under load. Other useful cuts:
pushes sent today (`index1 = 'rj:PushSend' AND blob2 = 'launch-change' AND blob3 = 'sent'`), whether a stream-live went out (`blob2 = 'change:stream-live'`), LL2 calls that were not `200`
(`index1 = 'rj:Ll2Call' AND blob3 != '200'`), errors by class and deploy (`index1 = 'rj:Error'`, group by `blob3, blob1`).
Grafana can also read it through the SQL API.
