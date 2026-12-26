# Backend security baseline

The baseline the backend meets before any future mirror is considered (#23). It covers the
Cloudflare Worker in [`backend/`](../backend/). Terms follow [`CONTEXT.md`](../CONTEXT.md).
Per [ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md), Home and Follows never
leave the phone, so the backend has no personal data to protect, only to avoid collecting.

## Threat checklist

Each item is either done, with what enforces it, or open, with the ticket that will close it.

### Transport

- [x] **TLS only.** The Worker refuses plain-http requests with `403` instead of redirecting,
  since a redirect would still answer over plain http. Local dev serves https
  (`dev.local_protocol` in `wrangler.jsonc`). Enforced by test (`test/security.test.ts`, "TLS only").
- [ ] **HSTS on the custom domain.** The Worker now answers on `rocketjunkie.earthtoorbit.space` as well as
  `workers.dev` ([cloudflare.md](cloudflare.md)). The Worker refuses plain http either way (above), and the
  app only calls `https`. HSTS for the new name is a zone setting (dashboard, SSL/TLS, Edge Certificates) that
  covers every hostname on `earthtoorbit.space`, so it is the owner's call; still open under
  [#25](https://github.com/crow50/rocket-junkie/issues/25).

### Abuse

- [x] **Per-client rate limiting.** 60 requests per client per 60 seconds through Cloudflare's
  Rate Limiting binding (`CLIENT_LIMITER`), keyed on the client IP (`CF-Connecting-IP`).
  Over the limit, the client gets `429` with `Retry-After: 60`; other clients are unaffected.
  Enforced by test ("rate limiting"). The binding's counters are kept per Cloudflare
  location and are approximate by design: it limits abuse, it is not an exact quota.
- [x] **Input validation.** Each route states the methods and query parameters it accepts;
  anything else is refused before a handler runs: `404` for an unknown path, `405` with an
  `Allow` header for a wrong method, `400` for an unexpected query parameter. Enforced by test
  ("input validation"). New routes follow the same rule.
- [x] **The read API takes no query parameters.** `GET /launches` and `GET /launches/:id`
  ([#5](https://github.com/crow50/rocket-junkie/issues/5), [contract](api.md)) accept none, so
  the rule above refuses any with `400`. The Launch id in the path must be a positive decimal
  integer; anything else is `404`. Enforced by test ("input validation", and "GET /launches/:id"
  in `test/read-api.test.ts`). The first route that takes parameters must validate each one's
  type and range.
- [x] **CORS closed.** No response carries any `Access-Control-Allow-*` header, so no
  browser page on another origin can read the API, and preflight requests are refused. The
  app is native Android and does not need CORS. Enforced by test ("CORS closed").

### Secrets

- [x] **Secrets only in Worker secrets.** No secret is in the repository, in `wrangler.jsonc`
  `vars` (which are plain text and shown in the dashboard) or in CI. A secret is set with
  `npx wrangler secret put <NAME>`; local values go in `backend/.dev.vars`, which is
  git-ignored. CI needs no secrets and does not deploy.
- [x] **The Space Devs API key is read only from a Worker secret.** The poller (#4) takes it
  from the `LL2_API_KEY` secret, never from `vars`, and never logs it.
- [ ] **Set the API key on the live account** with `npx wrangler secret put LL2_API_KEY`.
  Ticketed in [#24](https://github.com/crow50/rocket-junkie/issues/24) and
  [#25](https://github.com/crow50/rocket-junkie/issues/25).
- [x] **The Sentry DSN is a Worker secret** (`SENTRY_DSN`), https only, read only by `src/telemetry.ts` and
  never logged. Without it nothing is reported. A DSN is an ingest key, not a login; it is still kept out of the
  repository so it can be rotated without a code change.
- [x] **FCM service credentials are a Worker secret** (`FCM_SERVICE_ACCOUNT`), read only by the push
  client, never logged, and sent only to `oauth2.googleapis.com` (a service account naming another token
  endpoint is refused). Without it push is off. Enforced by tests (`test/fcm.test.ts`,
  `test/push-settings.test.ts`); see [push.md](push.md).
- [ ] **Set the FCM secret on the live account** (`npx wrangler secret put FCM_SERVICE_ACCOUNT < key.json`)
  once the Firebase project exists ([#25](https://github.com/crow50/rocket-junkie/issues/25)).

### Personal data

- [x] **None stored.** D1 holds Launches, Pads, Streams, References and their Provenance
  only. There are no accounts, push tokens, locations or device identifiers. A Pad's
  latitude and longitude are the Pad's, not a user's.
- [x] **None logged by our code.** See the logging policy below. Enforced by test ("logs"), which sends a
  request carrying an IP, a user agent and a location, including one that fails, and checks
  that no log line contains any of them. This is about the lines the Worker writes. See the next item for
  Cloudflare's own.
- [ ] **Cloudflare's invocation logs are ON, for now (owner's decision, 2026-12-19).** The owner wants as much to
  debug with as possible while the app is built, and will scope it back
  (`observability.logs.invocation_logs: true` in `wrangler.jsonc`, in `previews` too). Workers Logs then also
  keeps Cloudflare's own per-request record, which includes the URL and request metadata, so "None logged" no
  longer covers what Cloudflare keeps, and the privacy policy and Play data-safety form have to say so
  ([#26](https://github.com/crow50/rocket-junkie/issues/26)). Traces stay off. To go back: set it to `false`.
- [ ] **Confirm on the live account** the observability setting matches `wrangler.jsonc` and that no Logpush job
  or other log export is enabled. Ticketed in
  [#25](https://github.com/crow50/rocket-junkie/issues/25).
- [x] **Error reports carry no client data.** When `SENTRY_DSN` is set, unexpected errors go to the owner's
  GlitchTip by class and stack only: no message, request, URL, header, IP, user agent, location or `cf` data,
  with every `dataCollection` category off. Enforced by test (`test/telemetry.test.ts`); see
  [error-reporting.md](error-reporting.md).
- [x] **Weather services see the Worker, not a phone.** The Worker calls the National Weather Service and MET Norway with
  the public coordinates of a Pad and a User-Agent that names the app and the owner's contact URL (both services ask for
  it). Nothing about a user or a phone goes with it (#16). The opt-in weather at the user's own location is a separate switch, off by default: it sends Home rounded
  to about 11 km, and the phone's address, to the weather service and to nobody else (see
  [error-reporting.md](error-reporting.md#weather-where-you-are-the-one-other-thing-that-leaves-the-phone)). The privacy policy names both services ([#26](https://github.com/crow50/rocket-junkie/issues/26)).
- [x] **NASA's image library sees the Worker, and NASA's storage sees the phone.** The Worker searches `images-api.nasa.gov` by a mission or
  event name, with no key and a User-Agent that names the app and the owner's contact URL; nothing about a user goes with it (#31). The pictures
  themselves are not stored or proxied by us: the app loads them (through Coil) from `images-assets.nasa.gov`, so NASA sees the phone's
  IP address and the picture asked for, only on a Launch or Event page that has pictures. The app loads only https pictures on `nasa.gov`
  hosts. List this for the privacy policy and the data-safety form ([#26](https://github.com/crow50/rocket-junkie/issues/26)).
- [x] **The ad network sees the phone.** The Google Mobile Ads SDK (one native advanced ad in the list, #21) collects the IP address, product interactions, diagnostics and device identifiers (the advertising ID, the app set ID),
  after the consent form and not at all for a Supporter. The list and what Google says are in [ads.md](ads.md#what-the-sdks-collect-input-to-the-play-data-safety-declaration-26). The app does not claim to be non-tracking (ADR-0002).
- [x] **Google Play sees the Supporter purchase.** The Play Billing Library (#22) asks the Play Store app which purchases this Google account has made for the app; the app keeps one boolean on the phone and sends nothing about it to the Worker or to error reports. What the app stores and the Play Console setup are in [supporter.md](supporter.md); read Google's own Play Billing data disclosure when filling the data-safety form (#26).
- [ ] **Describe this in the privacy policy and Play data-safety form**, including the opt-in crash reports and
  the anonymous usage events ([error-reporting.md](error-reporting.md)). The in-app sheet behind the "Crash
  reports and usage" button is the privacy notice until then. Ticketed in
  [#26](https://github.com/crow50/rocket-junkie/issues/26).

### Supply chain

- [x] **Dependency audit in CI.** The Backend workflow runs `npm audit --audit-level=high`
  after `npm ci`, so a known high or critical advisory fails the run. Dependencies are
  pinned to exact versions with a lockfile, and GitHub's security updates open pull requests
  for advisories.
- [x] **CI holds no credentials.** The workflow has read-only `contents` permission, checks
  out with `persist-credentials: false` and uses no secrets.

### Outbound calls

- [x] **Launch Library 2 responses are untrusted input.** The poller (#4) checks each launch
  object against the shape its normalizers rely on (`src/ll2/shape.ts`). One that fails is
  skipped and counted, and the rest of the poll goes on. Normalizers write through the domain
  module, unknown status and precision values pass through as data, and no raw payloads are
  stored (ADR-0004).
- [x] **Outbound calls are budgeted.** The poller records each LL2 call before making it and
  stays within `LL2_CALLS_PER_HOUR`, backing off when LL2 refuses or is unavailable, so a
  fault on either side cannot turn into a flood of calls.

## Logging policy

Counts of what the Worker did (Launch Library 2 calls, push messages, errors) are written to Workers Analytics
Engine under the same rules, as numbers and fixed labels only: [metrics.md](metrics.md).

The Worker writes one log line per request, as JSON:

```json
{"method":"GET","route":"/health","status":200}
```

- `method` is the HTTP method, or `OTHER` for anything non-standard.
- `route` is the route's fixed pattern, or `unmatched`. Never the raw path, which for an
  unknown request could carry anything.
- `d1`, on routes that read the database, is how many D1 queries, rows read and rows written the
  request used (`{"queries":1,"rowsRead":1,"rowsWritten":0}`): numbers, never a query or a value.
- `status` is the response status, including `403`, `404`, `405`, `400` and `429`, so refused
  and rate-limited traffic shows up as a pattern without saying who sent it.

The poller (#4) writes its own lines, `ll2-poll`, `ll2-poll-error` and `ll2-next-due-failed` (the error's class only, when it could not store when the next tick is due), with what each tick
planned and did, how many records it counted and its `d1` usage. They come from a cron trigger, not from a
client, so they hold no client data. On a failure they include the error's message, which
comes from LL2 or D1, not from a request.

Push (#17, [push.md](push.md)) adds four lines, none with a key, token, topic or device: `push-disabled`
(why push is off: a fixed sentence about the secret or prefix, never its value), `push-failed` (the error's
class and a count), `push-send-failed` (the HTTP status of a message FCM refused) and `push-capped` (how many
messages a tick dropped). The tick's `ll2-poll` line also carries `push: { detected, sent, failed, kinds }`, as numbers: `kinds` counts the messages sent and failed by what they were about (`target-time`, `status`, `scrub`, `stream-live`, `stream-ended`), never which Launch.

Error reporting (see [error-reporting.md](error-reporting.md)) adds one line, `sentry-disabled`, once per isolate, when the
`SENTRY_DSN` secret is set but is not a valid https DSN. It is a fixed sentence and never holds the value.

It never logs the client IP, user agent or other headers, the query string, the raw path,
a request body, or anything else that could locate or identify a person or device.

### Errors

An unexpected error while answering a request is caught at the entry point. The client gets a bare `500` with no
detail, and the log line adds the error's class only:

```json
{"method":"GET","route":"/health","status":500,"error":"TypeError"}
```

The error's message and stack are not logged, because a message can echo request data.
To debug, reproduce locally, where the full error is visible.

### Abuse response

1. Watch the share of `429` and `4xx` lines per route in Workers Logs.
2. If one client's traffic is still a problem under the rate limit, block it with a
   Cloudflare WAF rule in the dashboard. That is a manual, temporary step, and its IP is
   not written anywhere else.
3. If abuse is widespread, lower the limit in `wrangler.jsonc` (`ratelimits`) and redeploy.
