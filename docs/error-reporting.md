# Crash and error reporting

Where errors from the app and the Worker go, and what they may and may not hold. Both send to the owner's own
GlitchTip (a Sentry-compatible receiver), never to a third party. See
[ADR-0010](adr/0010-opt-in-error-reporting-to-our-own-glitchtip.md) for why.

|  | Android app | Worker |
|---|---|---|
| SDK | `io.sentry:sentry-android-core` | `@sentry/cloudflare` |
| GlitchTip project | `rocket-junkie-android` | `rocket-junkie-worker` |
| Who turns it on | the user, with the switch under the **Crash reports** button at the top of the list. Off by default. | the owner, by setting the `SENTRY_DSN` Worker secret |
| Where the DSN is kept | a Gradle property, `rocketjunkie.sentryDsn`, outside the repository | a Worker secret |
| Without a DSN | nothing is sent, and the app shows no switch | nothing is sent |

No DSN is committed. A Sentry DSN is an ingest key, not a login: it only lets someone send events to that
project. It still ships inside every APK that has one, so treat it as public, and keep it out of the repository
so it is not harvested from here and can be rotated without a code change.

## What a report holds

Only these, for a crash in the app or an error in the Worker:

- the exception's **class** and its **stack** (function, module, line);
- the **release** (`app.rocketjunkie@<version>` or `rocket-junkie-backend@<commit>`) and environment;
- for the app: the phone's **model and manufacturer**, **Android version** and app version and build.

## What a report never holds

Location or Home, what the user follows, any ID for the user or the device (the SDK's install id, device id,
serial, device name), an IP address, the error's **message** (code can put what it was given into one, and for
Home that is a place the user lives), breadcrumbs, request URLs, headers, cookies, query strings, bodies, local
variables, screenshots, view hierarchies, sessions and performance traces.

This is enforced twice, and tested, so a later SDK default cannot quietly widen it:

1. **Switched off in the SDK.** The Android options turn each automatic collector off by name
   (`configureReporting`, `app/.../telemetry/ErrorReporting.kt`). The Worker sets every `dataCollection`
   category to off with `satisfies ExhaustiveDataCollection`: a new category in a later SDK is a build error
   until someone decides on it. (SDK v11 has no `sendDefaultPii`; its `dataCollection` defaults collect
   headers, cookies, query strings and bodies, so leaving it unset is not safe.)
2. **Scrubbed before sending.** `beforeSend` removes the rest and rebuilds `contexts` from an allow-list
   (`scrubEvent` in the app, `scrubEvent` in `backend/src/telemetry.ts`).

The receiving project also has IP scrubbing on, for events that arrive through a tunnel.

Tests: `app/src/test/.../telemetry/` runs the real Android SDK with the app's options and searches the envelope
it would send for a Home, an IP address, a device name and a device id. `backend/test/telemetry.test.ts` does the
same for the Worker, with a request that carries an IP, a user agent, a location and Cloudflare's `cf` data.

## Android: building with a DSN

Reports are available only in a build that has a DSN. CI builds have none, so they show no switch. To build one
that can report, give Gradle the DSN of the `rocket-junkie-android` project, outside the repository:

```
# ~/.gradle/gradle.properties (or the GRADLE_USER_HOME you build with), or -Procketjunkie.sentryDsn=...
rocketjunkie.sentryDsn=https://<key>@<public GlitchTip host>/<project id>
```

The SDK's own start-up is off in the manifest (`io.sentry.auto-init`), so it never runs on its own. The app
starts it at launch only if the user has turned the switch on, and `Sentry.close()` stops it as soon as they
turn it off. ANR and native tombstone reporting, sessions and the NDK handler are off: it reports crashes.

## Worker: turning it on

```
cd backend
npx wrangler secret put SENTRY_DSN     # the rocket-junkie-worker project's DSN, https only
```

A DSN that is not `https`, or has no key or project id, is refused and the Worker logs the fixed line
`sentry-disabled` (never the value). Unexpected errors in a request, and a failed cron tick, are reported by
class and stack; the existing log line (`docs/security.md`) is unchanged.

## Where the DSNs and the receiver are

The receiver, its projects, the public hostname and how it is exposed (a Cloudflare Tunnel that forwards only
the two projects' `/api/<id>/envelope/` paths) are documented for operators in
`claude-workspace/sentry/README.md` on the machine that runs it, not here.
