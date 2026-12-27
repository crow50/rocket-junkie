# Crash and error reporting, and usage events

Where errors from the app and the Worker go, and what they may and may not hold. Both send to the owner's own
GlitchTip (a Sentry-compatible receiver), never to a third party. The app also sends anonymous usage events
(see below), through the same switch, to the owner's own Umami as well. See
[ADR-0010](adr/0010-opt-in-error-reporting-to-our-own-glitchtip.md) for why.

|  | Android app | Worker |
|---|---|---|
| SDK | `io.sentry:sentry-android-core` | `@sentry/cloudflare` |
| GlitchTip project | `rocket-junkie-android` | `rocket-junkie-worker` |
| Who turns it on | the user, with the switch in **Settings**, under **Crash reports and usage**. Off by default. | the owner, by setting the `SENTRY_DSN` Worker secret |
| Where the DSN is kept | a Gradle property, `rocketjunkie.sentryDsn`, outside the repository | a Worker secret |
| Without a DSN | no crash reports (the app still has a switch if it has an Umami address, below) | nothing is sent |

No DSN is committed. A Sentry DSN is an ingest key, not a login: it only lets someone send events to that
project. It still ships inside every APK that has one, so treat it as public, and keep it out of the repository
so it is not harvested from here and can be rotated without a code change.

## Usage events (app only)

Besides a crash, the app sends a closed list of events (`UsageEvent` in `ErrorReporting.kt`). Each is a fixed
name and nothing else varies. They go only when the same switch is on, and a switch that is off, or a build with
nothing to send to, sends and queues nothing.

**Broadened on 2026-12-19, on purpose, while the app is being built.** Until then there were four reminder counts
and no phone model. The owner asked for as much as is useful for building and debugging, to be scoped back
afterwards. What is still never collected is below, and did not change. Scoping back is deleting entries from the
enum, and the fields from `UmamiClient`, with the notice (`error_reports_*` strings) following.

Where each goes:

| Receiver | Gets | Why |
|---|---|---|
| GlitchTip | crashes, and the four reminder events | an error tracker keeps every event it is sent, so it gets only the few that answer a question |
| Umami (the owner's, `UmamiReporter`) | every event below | a usage counter: screens as page views, the rest as named events |

| Event | When |
|---|---|
| `reminder_on_time`, `reminder_late_1_to_5_min`, `reminder_late_5_to_30_min`, `reminder_late_over_30_min` | A reminder went off, and how late. Without the exact-alarm permission Android may hold one back by up to an hour ([alerts.md](alerts.md)); this is how the owner learns how often that happens on real phones. |
| `app_opened` | A session began: the screen started in a process that had not shown one (a cold start, including one Android restored from saved state), or the app had been out of sight for more than 5 minutes. A rotation, a quick return from another app (the YouTube app and back) or a push that starts the process without a screen is not one. It counts sessions, so it is not the number of times the screen was created. |
| `reporting_turned_on` | The user has just turned the switch on. |
| `screen_list`, `screen_launch_page`, `screen_event_page`, `screen_watch`, `screen_home_setup`, `screen_settings` | Which kind of screen shows. Page views in Umami (`/list`, `/launch`, `/event`, `/watch`, `/home`, `/settings`). Never which Launch or Event. |
| `alert_opened`, `stream_alert_opened` | A tap on an alert, or on a "Stream is live" alert, opened the app. |
| `stream_started_in_app` | The in-app player was asked to play a Stream: a tap on the Watch panel or on another Stream, or a page that opened already playing one (a live item of the strip, a "Stream is live" alert; counted once). |
| `stream_started_external` | A Stream was opened outside the app (the YouTube app or a browser): the Watch button on the Next up card, or a Stream the app cannot play itself. |
| `stream_failed` | The in-app player reported it cannot play the Stream (once per Stream, however often the player says so). |
| `stream_open_in_youtube` | "Open in YouTube" was tapped under the player or on the failure message. |

`screen_watch` (`/watch`) only says that the Watch screen was shown (a page opened with a Stream chosen). It is not a stream start: a start is one of the `stream_started_*` events, and the Watch panel on an ordinary Launch page never produces `/watch`. None of these says which Launch, Stream, publisher or video.
| `followed`, `auto_followed`, `unfollowed` | A Launch was followed by hand, by the Visibility rule (one event per round), or unfollowed. Only when something changed. |
| `home_set`, `home_cleared` | Home was set or cleared. Never where. |
| `auto_followed_1_to_3`, `auto_followed_4_or_more` | Beside `auto_followed`: how many Launches that round of auto-following followed, in two buckets ([#89](https://github.com/crow50/rocket-junkie/issues/89)). Never which. |
| `sighting_saw`, `sighting_did_not_see`, `sighting_skipped` | The answer to "Did you see it?". Never which Launch. |
| `theme_changed` | The theme was changed. Never to which. |
| `notifications_allowed`, `notifications_denied` | The answer to the system's question about notifications, asked once when something is first followed. The alerts funnel: a follow with the answer "denied" can never remind (#87). |
| `exact_alarms_turned_on` | The user came back from the system switch with exact alarms now on, so reminders stop being late by default ([alerts.md](alerts.md)). Counted once, when it turns on. |
| `home_set_typed`, `home_set_phone_under_5s`, `home_set_phone_5_to_15s`, `home_set_phone_15_to_30s`, `home_set_phone_over_30s` | How Home was set, besides `home_set`: typed, or from the phone's location and how long the wait for it was ([#92](https://github.com/crow50/rocket-junkie/issues/92)). Never where. A search that finds nothing counts nothing. |
| `list_offline`, `list_failed`, `list_stale` | The list showed no connection (the screen or the banner), an error (the screen or "Couldn't refresh"), or the stale-data warning. Counted when it appears, not on each redraw. |
| `push_received` | A push data message about a Launch arrived and could be read. The other half of "did my alert come". Never which Launch. |
| `provenance_sheet_opened`, `visibility_sheet_opened` | "Why am I seeing this?" or the Visibility explanation was opened. Once per opening. |

When reporting is switched on, the screen already showing is counted right after `reporting_turned_on`, so a session is not missing its start (#87).

Left out on purpose, for now: refreshes, reference links opened, scrub-chain taps and picking another Stream. Left out for good: anything with a Launch id, a Stream or video id, coordinates or search text.

Every Umami event also carries, so a bug can be matched to a phone: the **app version** (with the commit it was built from, `0.1.0+<commit>`) and **build type**, **Android
version and SDK level**, the phone's **make and model**, its **language** and **screen size**. They are
the same for every phone of one model, version and language, so they are no ID. A named event carries the screen
it happened on (`/list`, ...). GlitchTip's reminder events keep their old shape: the name, release,
environment, app version and Android version, and no model.

Umami works two things out itself: the operating system and device kind (from the user agent the app sends,
`Mozilla/5.0 (Linux; Android <version>; <model>) RocketJunkie/<version>`, which has to start like a browser's or
Umami drops the event) and a **country**, from the connection. It keeps **no IP address** (its `session` table has
none) and the notice says so. Region and city are kept if Umami can work them out; it did not for the one
connection tried.

A message that is not on the list is dropped by `scrubEvent`, and a crash never keeps one, so the list cannot
grow by accident: adding an event is a change to the enum, to this table and to the text in the switch's sheet.

## Weather where you are (the one other thing that leaves the phone)

Off until the user turns it on in Settings, after a dialog that says what it reveals (#16). When on, the phone asks the
National Weather Service (a place in the US) or MET Norway (anywhere else, or where the Service does not cover it) for the
cloud cover forecast where Home is, and uses it as the sky cover in the Visibility estimate.

"A place in the US" is the 50 states, DC and the territories the Service forecasts for (Puerto Rico, the US Virgin Islands, Guam, the
Northern Mariana Islands, American Samoa) (#169). The phone decides it from Home itself, against a coarse outline built into the app
(`UsOutline.kt`, made by `scripts/us_outline.py` from Natural Earth's public-domain borders), and the answer never leaves the phone. A
place in Canada, Mexico, Cuba or anywhere else outside it goes to MET Norway alone: nothing about it is sent to the Service. The outline
is the US land widened by about 8 km into the sea and cut at every other country's land, then simplified, so near a land border it is
good to about 3 km: a place closer than that to the Canadian or Mexican border can fall on either side. A 404 from the Service
still falls back to MET Norway.

- **What is sent:** Home rounded to one decimal place (about 11 km), nothing else about the user. The services also see the
  phone's IP address and the time, as any website does, and a `User-Agent` of `RocketJunkie/<version> (the project's address)`,
  which names the app, not the phone or its owner.
- **To whom:** the weather service only. Nothing goes to our Worker, GlitchTip or Umami, and no usage event says whether it is on.
- **What is kept:** the forecast for that rounded place, on the phone, until it expires (15 minutes to 6 hours); turning the switch
  off, or clearing Home, deletes it.
- **Not the same as** the Worker's forecast for launch pads: that is fetched by the Worker from a pad's public coordinates and
  involves no phone ([api.md](api.md#weather)).

## What a report holds

Only these, for a crash in the app or an error in the Worker:

- the exception's **class** and its **stack** (function, module, line);
- the **release** (`app.rocketjunkie@<version>+<commit>`, for example `app.rocketjunkie@0.1.0+3f9c2a1b7d44`, `+local` for a local build, or `rocket-junkie-backend@<commit>`) and environment;
- for the app: the phone's **model and manufacturer**, **Android version** and app version and build (the commit it was
  made from). Not the firmware: the SDK also reads the full firmware build string and a build id for the model, and
  `scrubEvent` drops both, since the switch's sheet promises the model and the Android version and nothing finer.

## What a report never holds

(The same goes for a usage event.) Location (exact; see above for the country Umami works out) or Home, what the user follows, any ID for the user or the device (the SDK's install id, device id,
serial, device name), a full IP address (GlitchTip keeps a masked network prefix, below), the error's **message** (code can put what it was given into one, and for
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

The receiving project has IP scrubbing on, and that is **not** the same as no address. The SDK sends none, but
GlitchTip fills in the connection's address itself, and through the tunnel that is the sender's real address (from
Cloudflare's `CF-Connecting-IP`), not Cloudflare's. With scrubbing on it keeps a masked form: seen on 2026-12-19
for a crash from the test phone, `user.ip_address` was `2603:9001:9840:a27::`, the IPv6 network prefix with the
rest zeroed. That is not the phone's address, but it is the home network's, so the sheet says it. Umami keeps no
address at all (its `session` table has no such column), only a country. To keep none in GlitchTip the address
would have to be removed at the edge, before it arrives; Cloudflare's "remove visitor IP headers" transform does
that for the whole zone, which would also take away the Worker's rate-limit key (`CF-Connecting-IP`), so it is
not set.

Tests: `app/src/test/.../telemetry/` runs the real Android SDK with the app's options and searches the envelope
it would send for a Home, an IP address, a device name and a device id. `backend/test/telemetry.test.ts` does the
same for the Worker, with a request that carries an IP, a user agent, a location and Cloudflare's `cf` data.

## Android: building with the addresses

Nothing here is in the repository. A build has a switch only if it has a GlitchTip DSN, an Umami address and site,
or both; each unlocks its own part. Give Gradle the values, outside the repository:

```
# ~/.gradle/gradle.properties (or the GRADLE_USER_HOME you build with), or -P on the command line
rocketjunkie.sentryDsn=https://<key>@<public GlitchTip host>/<project id>       # the rocket-junkie-android project
rocketjunkie.umamiUrl=https://<public host>                                      # https; the app adds /api/send
rocketjunkie.umamiWebsiteId=<the Umami site's id>                                # release builds
rocketjunkie.umamiWebsiteIdDebug=<a second Umami site's id>                      # debug builds only (#88)
```

A **debug build never reads the live site's id**: it sends usage to its own Umami site, so the test phone, CI checks and a
device run never mix with real users, and a debug build with no debug id sends none. The sites are in
`umami/README.md` of the workspace (`rocket-junkie-debug`). Device runs add noise to the debug site, never the live one.

An Umami address that is not `https` is refused, except a loopback one (`UmamiConfig`).

**CI builds** get them from the repository's Actions settings, which the workflow passes to Gradle for the APK
build only: the secret `SENTRY_DSN` and the variables `UMAMI_URL` and `UMAMI_WEBSITE_ID_DEBUG` (the CI APK is a debug build, so it
uses the debug site; the release build is made without a site id). Without them the APK has no switch, as before.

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

**Reach, as of 2026-12-19: public, for ingest only.** A Cloudflare Tunnel (outbound only, no port open)
forwards exactly three paths on the owner's public host: `POST /api/2/envelope/` and `/api/3/envelope/`
(GlitchTip, the app's and the Worker's projects) and `POST /api/send` (Umami's event endpoint). Everything else on
that host, including both web interfaces, is a 404 at the edge. So a phone on mobile data or any Wi-Fi reaches
them, and so does the Worker, which needs `https`. The operator's notes (the tunnel, how to add a path, how to
stop it) are in `claude-workspace/sentry/README.md` on the owner's machine.

Anyone who has a project's key or Umami's site id can post events to it, and both are in every APK. The answer is
what the notes already say: rotate a key, stop the tunnel, or put a rate limit on the host at the edge (ADR-0010),
which is not set up. Umami's `default` site is what the events go to until the owner makes a site for this app;
the id is a build setting, so changing it needs no code.

A debug build blocks unencrypted HTTP except to the phone's own `127.0.0.1`. To try reporting from a phone at
home against a receiver that is not public, use an address with host `127.0.0.1` and
`adb reverse tcp:<port> tcp:<port>`, and remove it afterwards with `adb reverse --remove tcp:<port>`.
