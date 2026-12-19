# Cloudflare: the Worker's name, and the free features around it

What the owner's Cloudflare account has for Rocket Junkie beyond the Worker itself. Limits were checked against
Cloudflare's documentation on 2026-12-19; they change, so recheck before relying on a number.

## The Worker's own name

| Address | Notes |
|---|---|
| `https://rocketjunkie.earthtoorbit.space` | The address the app reads from (`rocketjunkie.apiBaseUrl` in `gradle.properties`). A Worker Custom Domain on the owner's zone `earthtoorbit.space`. |
| `https://rocket-junkie.baker5792.workers.dev` | Still on. Every build made before the switch uses it, so it must keep answering. |

- It is declared in `backend/wrangler.jsonc` (`routes` with `custom_domain: true`). Cloudflare creates the DNS record
  and the certificate itself, so there is no record to maintain. The zone must be on the same account as the Worker;
  it is.
- **`"workers_dev": true` must stay next to `routes`.** Wrangler infers `workers_dev: false` as soon as `routes`
  exists, and the next deploy would switch off the `workers.dev` address under every installed app.
- A Custom Domain cannot be created on a hostname that already has a CNAME record. Cloudflare's documented limit is
  100 Custom Domains per zone; the docs do not split it by plan, and it was created without trouble on this Free-plan
  zone. Previews are separate Workers and do not get the name.
- It was attached on 2026-12-19 with the Workers API (`PUT /accounts/<id>/workers/domains`, service `rocket-junkie`,
  environment `production`) before this configuration was merged, so the name worked at once. The `routes` entry makes
  the repository agree with the account.
- Not set: HSTS. It is a zone-wide setting, see [security.md](security.md).

## Counts of what the Worker did

Workers Analytics Engine, free: [metrics.md](metrics.md).

## Edge rules on the telemetry host (`glitchtip.earthtoorbit.space`)

That host is a Cloudflare Tunnel on the owner's Raspberry Pi that forwards only the error and usage-event ingest
paths to GlitchTip and Umami (setup and operations are in the workspace's `sentry/README.md` and `umami/README.md`,
outside this repository). The app's DSN ships inside the APK, so anyone can post to it. Two free features are
relevant, and both are dashboard changes, not repository ones:

- **A rate-limiting rule** on that host. The free plan allows **one** rule, counted per IP, over 10 seconds, blocking
  for 10 seconds, and it can match on the URI path but not the hostname, so it applies to the whole zone. Exact values
  and the steps are in `sentry/README.md`, "Rate limit (Cloudflare WAF)". It slows one noisy client; it does not stop
  a flood spread over many IPs. Rotating the DSN key and GlitchTip's `event_throttle_rate` are the other defences.
- **Zero Trust Access** for the GlitchTip and Umami dashboards. Neither dashboard has a public hostname (the UIs are
  LAN and Tailscale only), and the one public hostname must stay open to phones, so there is nothing to put Access
  in front of today. `sentry/README.md`, "Zero Trust Access", has the steps for the day a dashboard is published.
