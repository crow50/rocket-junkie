# Crash and error reporting, and usage counts

Where errors from the app and the Worker go, and what they may and may not hold. Both send to the owner's own
GlitchTip (a Sentry-compatible receiver), never to a third party. The app also counts a few anonymous events
(see below), through the same switch and to the same place. See
[ADR-0010](adr/0010-opt-in-error-reporting-to-our-own-glitchtip.md) for why.

|  | Android app | Worker |
|---|---|---|
| SDK | `io.sentry:sentry-android-core` | `@sentry/cloudflare` |
| GlitchTip project | `rocket-junkie-android` | `rocket-junkie-worker` |
| Who turns it on | the user, with the switch under the **Crash reports and usage** button at the top of the list. Off by default. | the owner, by setting the `SENTRY_DSN` Worker secret |
| Where the DSN is kept | a Gradle property, `rocketjunkie.sentryDsn`, outside the repository | a Worker secret |
| Without a DSN | nothing is sent, and the app shows no switch | nothing is sent |

No DSN is committed. A Sentry DSN is an ingest key, not a login: it only lets someone send events to that
project. It still ships inside every APK that has one, so treat it as public, and keep it out of the repository
so it is not harvested from here and can be rotated without a code change.

## Usage counts (app only)

Besides a crash, the app counts a closed list of events (`UsageEvent` in `ErrorReporting.kt`). Each is a fixed
name and nothing else. They go only when the same switch is on, and one that is off or has no DSN sends and
queues nothing.

| Event | Meant to answer |
|---|---|
| `reminder_on_time` | A reminder went off within a minute of its time. The count that makes the next three mean something. |
| `reminder_late_1_to_5_min`, `reminder_late_5_to_30_min`, `reminder_late_over_30_min` | How late the system delivered one. Without the exact-alarm permission Android may hold a reminder back by up to an hour ([alerts.md](alerts.md)), and this is how the owner learns how often that happens on real phones. |

An event holds its name, the release and environment, the app version and the Android version. It does **not**
hold the phone model (a crash does), the Launch, its name or time, how far ahead the reminder was, or whether the
permission was given. The name is the only thing that varies, so a reader of the receiver sees counts of
four things and cannot tell phones apart. Alarms set by an older build carry no due time and are not counted.

A message that is not on the list is dropped by `scrubEvent`, and a crash never keeps one, so the list cannot
grow by accident: adding an event is a change to the enum, to this table and to the text in the switch's sheet.

## What a report holds

Only these, for a crash in the app or an error in the Worker:

- the exception's **class** and its **stack** (function, module, line);
- the **release** (`app.rocketjunkie@<version>` or `rocket-junkie-backend@<commit>`) and environment;
- for the app: the phone's **model and manufacturer**, **Android version** and app version and build.

## What a report never holds

(The same goes for a usage count.) Location or Home, what the user follows, any ID for the user or the device (the SDK's install id, device id,
serial, device name), an IP address, the error's **message** (code can put what it was given into one, and for
Home that is a place the user lives), breadcrumbs, request URLs, headers, cookies, query strings, bodies, local
variables, screenshots, view hierarchies, sessions and performance traces.

This is enforced twice, and tested, so a later SDK default cannot quietly widen it:

1. **Switched off in the SDK.** The Android options turn each automatic collector off by name
   (`configureReporting`, `app/.../telemetry/ErrorReporting.kt`), and sets every `dataCollection` category to
   off by name, which replaces the deprecated `isSendDefaultPii = false`. The Worker does the same with
   `satisfies ExhaustiveDataCollection`: a new category in a later SDK is a build error until someone decides
   on it. (SDK v11 has no `sendDefaultPii`; its `dataCollection` defaults collect headers, cookies, query
   strings and bodies, and in the Android SDK setting any one option makes every unset one collect, so
   leaving it unset is not safe.) A test (`ErrorReportingTest`) fails if a category is left unset or on.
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

The receiver and its two projects (`rocket-junkie-android`, `rocket-junkie-worker`, both with IP scrubbing on)
run on the owner's home server and are documented for operators in `claude-workspace/sentry/README.md` on that
machine, not here.

**Reach, as of 2026-12-19: the home network only.** The receiver listens on the server's LAN address and its
Tailscale address. A phone away from home Wi-Fi cannot reach either (a private address is not routable, and the
test phone has no Tailscale), so a report or count from a phone on mobile data or other Wi-Fi is not delivered.
The SDK is meant to keep an envelope it could not send and try again later, so it should arrive the next time
the phone is at home; that has not been tested here. The
Worker's `SENTRY_DSN` has to be `https`, so it cannot use this address at all.

Reports from everywhere need a public `https` address that forwards only the two projects' ingest paths
(`/api/<id>/envelope/`), for example a Cloudflare Tunnel, and a DSN that names it. That is not set up. It
exposes the receiver to the internet, which is the owner's decision, and the unauthenticated ingest then needs a
rate limit at the edge (ADR-0010).

A debug build blocks unencrypted HTTP except to the phone's own `127.0.0.1`, so a DSN naming the home server's
`http://` LAN address does nothing in one. To try reporting from a phone at home, use a DSN with host
`127.0.0.1:9000` and `adb reverse tcp:9000 tcp:9000` (the receiver's port), and remove it afterwards with
`adb reverse --remove tcp:9000`.
