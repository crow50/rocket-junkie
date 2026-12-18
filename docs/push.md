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
| `stream-live` | a Stream went live (Launch Library 2's `webcast_live` turned true) |

Nothing is sent for a Launch seen for the first time (including the next try that a scrub creates), for a
replay of data we already hold, or for a change between two states that get no alerts (Date TBD or Time
TBD before and after). A Launch that gains or loses a time known to the hour is sent, so the phone can
start or stop its reminders. A tick that finds several changes to one Launch sends one message.

Change detection reads nothing from D1 that the poll did not already read ([ADR-0007](adr/0007-stored-read-copies-and-quiet-ticks.md)).

## Topics

| Topic | Who is on it |
|---|---|
| `all` | every phone (the app subscribes to this one) |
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
A `stream-live` message changes no status or time, so it raises no alert yet; that is
[#19](https://github.com/crow50/rocket-junkie/issues/19).

## Secrets and logs

The service account's JSON key is the Worker secret `FCM_SERVICE_ACCOUNT`, never in the repository or
`wrangler.jsonc`. Without it push is simply off. An unusable one (or a bad prefix) logs
`push-disabled` with the reason, never the key, and polling carries on. The key is sent only to
`oauth2.googleapis.com` (the client refuses any other token endpoint), as a signed assertion; the access
token is kept in memory and never logged. No push token, user or device is stored or logged: the backend
knows topics, not phones.

## What only the owner can do

1. **Create the Firebase project** (FCM only; no Analytics), under
   [#25](https://github.com/crow50/rocket-junkie/issues/25).
2. **Make the service account key**: Project settings, Service accounts, Generate new private key. Then
   `cd backend && npx wrangler secret put FCM_SERVICE_ACCOUNT < key.json`, and delete the file.
3. **Register the Android app** `app.rocketjunkie` in the project and download `google-services.json` to
   `app/` (it holds project identifiers, not secrets).
4. **Tell the agent** it is there. Then the phone half is small:
   add `firebase-messaging` and the Google services Gradle plugin; a `FirebaseMessagingService` whose
   `onMessageReceived` calls `RocketJunkieApp.pushMessages.onMessage(remoteMessage.data)`; and
   `FirebaseMessaging.getInstance().subscribeToTopic("all")` at start. The parsing, the alerts and the
   topic names are built and tested already.
5. **Confirm on a real phone** that a message arrives in the foreground and the background.
