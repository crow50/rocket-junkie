# Push: the backend tells phones what changed

Issue [#17](https://github.com/crow50/rocket-junkie/issues/17), under
[ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md) and
[ADR-0009](adr/0009-push-is-data-only-and-best-effort.md). The backend is the only thing that talks to
Launch Library 2, so it is the only thing that notices a change. It tells phones by Firebase Cloud
Messaging (FCM). The phone decides what to show: Follows, Home and quiet hours never leave it.

## What is sent, and when

A message is sent when a poll finds that a Launch we already hold has changed:

| Change | When |
|---|---|
| `target-time` | the Target time or its precision changed |
| `status` | the status, as Launch Library 2 gives it, changed |
| `scrub` | the try was inferred Scrubbed ([#6](https://github.com/crow50/rocket-junkie/issues/6)); the message says `Scrubbed` |
| `stream-live` | a Stream went live (Launch Library 2's `webcast_live` turned true), sent once the Streams are stored (below) |
| `stream-ended` | Launch Library 2 turned `webcast_live` off after it was on ([#19](https://github.com/crow50/rocket-junkie/issues/19)) |

Nothing is sent for a Launch seen for the first time (including the next try that a scrub creates), for a
replay of data we already hold, or for a change between two states that get no alerts (Date TBD or Time
TBD before and after). A Launch that gains or loses a time known to the hour is sent, so the phone can
start or stop its reminders. A tick that finds several changes to one Launch sends one message.

### What the phone announces of a `target-time` change (#103)

The Worker sends every change; the phone decides what a person is told, so its reminders stay exact to the second.

| The change | The alert | The reminders |
|---|---|---|
| a move of a minute or more | "Target time moved from 16:01 to 16:10 EST (9 min later)", the day shown only where the two times are on different days | set again |
| a move under a minute, or a precision change within the same minute | none | set again to the new second |
| the first real time replacing the placeholder of a Launch that is To Be Confirmed | "Target time confirmed: Mon 21 Dec, 16:01 EST" | set again |
| any change once the status is Launch in Flight, Payload Deployed, Launch Successful, Launch Failure or Partial Failure (before or after it) | none: the status alert carries the news (LL2 tweaks the actual T-0 for hours after liftoff) | n/a |

An Event's moved date reads the same way, with its kind of thing in place of "Target time".

### `stream-live` waits for the Streams (#19)

The poll that sees `webcast_live` turn on holds only the Launch, not its Streams: those arrive with the
detailed lookup that follows, which the flag's change makes urgent (ADR-0006) and which can land a minute or
two later. The phone reads the Launch's Streams when the message arrives, so a message sent with the poll
found the previous try's Streams, none live, and the alert was dropped with no second message to follow
(Starship Flight 16, launch 46, 2026-12-21: sent 17:05:15Z, Streams stored 17:07:08Z).

So the poll that sees the flag turn on sends nothing for it and marks the push **owed**
(`stream_lookup.live_push_owed`). The first detailed lookup that stores a Stream Launch Library 2 says is
live sends `stream-live` in that same tick, after the writes, so the phone finds the Stream live.

- A Launch first seen with the flag already on is not news, as before: nothing is owed.
- If the lookup shows no live Stream (the flag is on and LL2's list has not caught up), the push stays owed
  for the next detailed lookup (an event, or the 24-hour and 1-hour lookups). It is not re-requested, so a
  Launch LL2 never lists a live Stream for sends nothing.
- If the webcast turns off first, the push is dropped, not kept: `stream-ended` is still sent, as before,
  and a later go-live is owed afresh.
- `stream-ended` is not held: with the flag off no Stream reads as live, so nothing can be stale.
- Other changes found in the same poll (a Target time move, say) go at once, as one message of their own.

Change detection reads nothing from D1 that the poll did not already read ([ADR-0007](adr/0007-stored-read-copies-and-quiet-ticks.md)).

## Topics

| Topic | Who is on it |
|---|---|
| `all` | every phone that follows something (the app joins this one, see "When the phone joins") |
| `pad-<LL2 Pad id>` | a phone that chose a Pad (later) |
| `agency-<LL2 agency id>` | a phone that chose an agency (later) |

A Launch's message goes to one **condition** naming its three topics, so a phone on several gets it once.
Characters other than letters, digits and `- _ . ~ %` become `_`. The `PUSH_TOPIC_PREFIX` var puts a prefix
on all of them (for example `test-`), so a test deploy never reaches real phones.

## The message

Data only (no `notification`), so the app decides what to show. Every value is a string; `""` means not
known.

```json
{ "message": {
    "condition": "'all' in topics || 'pad-80' in topics || 'agency-121' in topics",
    "data": {
      "type": "launch-update", "launchId": "7", "name": "Falcon 9 Block 5 | Starlink Group 12-1",
      "status": "To Be Confirmed", "targetTime": "2026-12-13T03:15:00Z",
      "targetTimePrecision": "Minute", "change": "target-time,status"
    },
    "android": { "priority": "high", "ttl": "3600s", "collapse_key": "launch-7" } } }
```

It carries the Launch's **current** values, not the old ones: the phone remembers what it last saw and
tells the two apart (`LaunchAlerts`). `launchId` is our own id, the read API's `id`. `collapse_key` makes a
newer message replace one still waiting for an offline phone; `ttl` drops one that waited an hour.

`backend/test/fixtures/push/launch-update.json` is this message. The backend test builds it and the
Android test `PushMessageContractTest` reads it, so neither side can change without the other failing.

## Events (#116)

An Event that changes is told to phones the same way, as its own message type, `event-update`, on its own topic.

| Change | When |
|---|---|
| `date` | the date or its precision changed, between two dates that are not both Date TBD / Time TBD or known only to the day (one that gains or loses a time known to the hour is sent, so the phone starts or stops its reminders) |
| `stream-live` | Launch Library 2's `webcast_live` turned true |
| `stream-ended` | it turned false after it was true |

- Found where the Events are stored (`storeEvents`), from the held row and the incoming values, so it costs no extra D1 query. An Event
  seen for the first time, one entering or leaving the list, and a replay are not news.
- Sent after the tick's writes, as the Launch messages are. The detailed response stores an Event's Streams in the same batch, so a
  `stream-live` is sent when the phone can already find the live Stream (no "owed" step as Launches have). A flag that flips in the
  normal-level list only (it carries no Streams) is sent too, and the phone reads whatever Streams the Event then has.
- At most 10 Event messages a tick, on top of the Launch ones; the rest are counted failed (`push-capped`, `kind: event`) and the phone
  catches up from the list. The tick's report has `eventPush: { detected, sent, failed }`.
- Topic: `events` (with `PUSH_TOPIC_PREFIX`). Every phone joins it; Follows stay on the phone.

```json
{ "message": {
    "condition": "'events' in topics",
    "data": {
      "type": "event-update", "eventId": "12", "name": "US EVA-103", "eventType": "Spacewalk",
      "date": "2026-12-29T13:00:00Z", "datePrecision": "Minute", "change": "date,stream-live"
    },
    "android": { "priority": "high", "ttl": "3600s", "collapse_key": "event-12" } } }
```

`eventId` is the read API's `id` (`GET /events/:id`); `eventType` is Launch Library 2's type name as given, which the phone's wording
uses ("Spacewalk starts in 10 minutes"). `backend/test/fixtures/push/event-update.json` is this message, built by
`push-event-message.test.ts` and read by the Android test `EventDataMessageTest`.

**On the phone.** `PushMessages` hands an `event-update` to its own `LaunchAlerts` for Events (its own memory, the 1 h and 10 min
reminders, the date-moved alert), keyed by the follow key `event:<eventId>`, so a Launch with the same number is never touched. A
`stream-live` or `stream-ended` goes to a second `StreamAlerts` that reads the Event (`GET /events/:id`) instead of a Launch and alerts on
the same **Stream live** channel; a tap opens the Event's page, with that Stream playing for a live one. Only followed Events do anything.
The phone joins `events` beside `all`, on the same terms (see "When the phone joins").

## Best effort

A message that cannot be sent is counted (`push.failed` in the tick's log line, and `push-send-failed` with
FCM's HTTP status) and not retried, and never fails a tick or changes what is stored. A tick sends at most
20 messages (each is a subrequest, which polling needs too); a burst past that, such as the first poll after
a long gap, sends the first 20 and counts the rest as failed (`push-capped`). A tick that fails part-way
still publishes what it had already stored, because the next poll would find those Launches unchanged. A phone that missed one catches up when it next reads the list
(`LaunchAlerts.sync` announces what changed since it last looked). An outbox table would make delivery
at-least-once; it costs D1 rows we are short of (ADR-0007), so it waits for a reason.

## On the phone

`PushMessages.onMessage` reads a message and hands it to `LaunchAlerts.onPush`, which records that a push
told of this Launch just now. A list the app read **before** that is older than what the phone knows, so
`LaunchAlerts.sync` leaves that Launch as the push made it. The list saved from the last run is not
authoritative until the server answers: it fills in Launches the phone has never heard of and cancels
nothing for being missing, so a follow made offline still gets its reminders and a push is never undone.
A `stream-live` or `stream-ended` message changes no status or time, so it raises no alert through
`LaunchAlerts`. It also goes to `StreamAlerts` (below).

## Stream alerts (#19)

When a message for a **followed** Launch says `stream-live` or `stream-ended`, the phone reads that Launch
from the read API (`GET /launches/:id`), because the message names no Stream. It then alerts on its own
channel, **Stream live** (`stream_live`), so it can be muted apart from the others:

| Alert | When | Tap |
|---|---|---|
| "Stream is live: *title*" | a non-hidden `youtube` Stream with `live: true` that the phone has not told of before | opens the Launch page with that Stream selected, playing |
| "Stream ended" | a Stream that was told of as live is no longer live (or no longer listed) | opens the Launch page |

- **Once per Stream.** The phone remembers, on the device and across restarts, which Stream ids it has
  told of (`StreamLedger`). The same Stream going live again after a drop is not told twice, and its end is
  not told twice either. A Stream never told of as live has no end alert.
- **One notification per Launch.** If several Streams go live together, only the best-ranked (the API's
  order) is shown; all count as told.
- **Provenance.** A Stream's `live` is Launch Library 2's claim and the Stream is shown as the API lists
  it. One we matched ourselves (Derived, third-party) is labelled "third-party, matched by us", as in the
  picker. Nothing else is inferred. There is only one source for "is it on", so there is nothing for
  truth discovery to weigh.
- **Quiet hours.** `QuietHours` is the seam. An alert held back is dropped, not delayed (a Stream that went
  live at 03:00 is old news at 07:00), but counts as told, so it is not announced later. The real quiet
  hours and the Visible override are [#39](https://github.com/crow50/rocket-junkie/issues/39); until it lands
  nothing is quiet.
- **Best effort, as the rest of push is.** If the phone cannot read the Launch, nothing is shown, and
  nothing retries. The backend no longer sends `stream-live` before the Stream is stored as live (above),
  so a read that finds no live Stream means the Stream really is not live. A message waiting for an offline phone is
  replaced by a newer one about the same Launch (`collapse_key`), which can lose a `stream-live`.

## Secrets and logs

The service account's JSON key is the Worker secret `FCM_SERVICE_ACCOUNT`, never in the repository or
`wrangler.jsonc`. Without it push is simply off. An unusable one (or a bad prefix) logs
`push-disabled` with the reason, never the key, and polling carries on. The key is sent only to
`oauth2.googleapis.com` (the client refuses any other token endpoint), as a signed assertion; the access
token is kept in memory and never logged. No push token, user or device is stored or logged: the backend
knows topics, not phones.

## The phone's half (built)

`PushService` receives a data message and hands it to `RocketJunkieApp.pushMessages`; `PushSubscription`
joins the topics `all` and `events` (with `-Procketjunkie.pushTopicPrefix=...` as the build's prefix, matching the backend's
`PUSH_TOPIC_PREFIX`), when it does (below). The Firebase libraries are in, but the Google services Gradle
plugin is applied **only when `app/google-services.json` exists**. Without it the app builds and runs, the
subscription says it is unavailable, and push is simply off, so nothing breaks before the file arrives.

### When the phone joins ([#171](https://github.com/crow50/rocket-junkie/issues/171))

Joining a topic is what makes Firebase create the installation id and the registration token and register them
with Google. So the phone does not join at start: a fresh install that follows nothing makes no call to Firebase
Messaging or Firebase Installations. The manifest sets `firebase_messaging_auto_init_enabled` to `false`, so Firebase
does not make a token by itself either.

`PushSubscription.sync(following, notificationsAllowed)` is what `MainActivity` calls, whenever the Follows change,
whenever the app comes back to the front, and with the answer to the notification question:

| Follows something | Notifications allowed | Result |
|---|---|---|
| no | any | not joined; a phone that had joined leaves `all` and `events` |
| yes | no (refused, or not asked yet) | not joined; a phone that had joined leaves |
| yes | yes | joins `all` and `events` (once; a joined phone stays joined and makes no further call) |

"Follows something" is any Follow, by hand or automatic, of a Launch or an Event. "Allowed" is Android's own answer
(`areNotificationsEnabled`), which is yes before Android 13. The question itself is asked at the first Follow, as
before (`NotificationPermissionPrompt`), so a Follow is when both happen.

Whether the phone has joined is kept on the phone (`push` preferences, `joined`) so a phone that has nothing to
join or leave never asks Firebase. An install from before this change, which joined at every start and wrote
nothing down, is treated as joined once, so it leaves at its next start if it follows nothing.

**What Google sees.** Firebase gives each install an installation id and a registration token, which Google
holds so FCM can reach the phone. They are never sent to our server, which knows topics and not phones (the
service ignores a new token). Analytics is not added and its collection is switched off in the manifest.
This belongs in the privacy policy and the Play data-safety form ("Device or other IDs", collected by
Firebase for message delivery) under [#26](https://github.com/crow50/rocket-junkie/issues/26).

## What the owner does

Done: the Firebase project, its service account, and the `FCM_SERVICE_ACCOUNT` secret.

1. **Register the Android app** `app.rocketjunkie` in the Firebase project (Project settings, Your apps) and
   download `google-services.json` into `app/`. **Commit it**: it holds project identifiers and a client API
   key, not secrets, and CI needs it to build an APK that receives push. In the Google Cloud console, restrict
   that API key to Android apps with the package `app.rocketjunkie` and the SHA-1 of `app/debug.keystore`
   (`keytool -list -v -keystore app/debug.keystore -storepass android`), so a copy of the key is of no use.
2. **Confirm on a real phone** (below).

## Testing delivery on a phone

With the file in place and a build installed (`scripts/device/phone install-ci`), follow a Launch and then:

- **Foreground and background, as the backend sends it:** wait for a real change, or send the fixture with
  an access token for the service account (`gcloud auth print-access-token`), changing `launchId` to a Launch
  the phone follows:
  `jq '{message}' backend/test/fixtures/push/launch-update.json | curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" https://fcm.googleapis.com/v1/projects/<project>/messages:send -d @-`
- Expect a status or Target time alert from the app; `adb logcat -s FirebaseMessaging` shows delivery. Send the
  same message again and expect none (a repeat is not a change).
- Repeat with the app swiped from Recents. Delivery to a force-stopped app does not happen: that is Android's rule.
