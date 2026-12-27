# Reminders and alerts on the phone

Per [ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md) the phone schedules its own
reminders for the Launches the user follows. This page is how that behaves on Android, measured on a
Samsung SM-S928U1 running Android 14, where a number is given (see [device-testing.md](device-testing.md)).

## How a reminder is set

One alarm per reminder point (24 h, 1 h and 10 min before the Target time by default), set again at each
refresh of the list and whenever a Launch is followed or unfollowed.

| Permission to set exact alarms | Alarm | When it arrives |
|---|---|---|
| Given (Alarms and reminders, `SCHEDULE_EXACT_ALARM`) | `setExactAndAllowWhileIdle` | **26 ms after its time** (`window=0`, `exactAllowReason=permission`). In forced deep Doze, unplugged, screen off: **64 ms after its time**. Android also limits alarms that go off in Doze (about one per 9 minutes per app, from its documentation), so two reminders due together can arrive minutes apart; not measured. |
| Not given | `setAndAllowWhileIdle` | Android chooses, within a window: **`window=+1h`** for reminders 14 to 15 hours ahead. In forced deep Doze, unplugged, screen off, a reminder due in 7 minutes (`window=+4m59s`) was **14 minutes late**: it came 3 seconds after the phone left Doze, and the phone's log said the alarm was deferred "due to freecess" (Samsung's app freezer) at the end of its window. Out of Doze it is expected to be about as late as the plain `set` call used before #39 (2 min 8 s late for a reminder due in 3 min). |

Measured on a Samsung SM-S928U1 running Android 17 (security patch 2026-11-05), screen on, charging. The
plain `set` call used before #39 was measured on Android 14: `window=` was 2 min for a reminder due in
3 min, 42 min for one due in an hour, and **1 h for one due a day ahead**. Read each alarm's `window=` with
`scripts/device/phone alarms`.

The app never assumes the permission. The user gives it on the system screen that the list's "Reminders can be
late" notice opens. "Not now" hides the notice for good, but a bell at the top of the list ("Allow exact
reminders") opens the same screen for as long as the permission is off, so it can be turned on later. The
permission is read again each time the app is returned to, and every refresh sets each pending reminder
again.

**Giving it** (seen on the phone above): Samsung applies the change when the user leaves the Alarms and
reminders screen, not when the switch is flipped. At that moment the system starts the app if it is not
running and tells it; `ExactAlarmPermissionReceiver` sets the reminders again from the saved list, and the
alarms were exact within a second, with the app closed. Going back into the app does the same.

**Taking it away** removes the app's exact alarms at that moment, and the app is not told. Reminders are lost
until the app is next opened, which sets inexact ones and shows the notice again. A user who turns it off
should know.

The permission is a special one that Google Play expects an app to justify in its listing (#26, #27).

## Followed Events (#116)

An Event is followed under its page key, `event:<id>`, in the same Follow store as the Launches (a Launch's key is its
Launch Library 2 id, a UUID, so the two never meet and existing Follows needed no change). A followed Event gets reminders 1 hour and 10
minutes before it starts, not the Launch lead times the user sets, and only if its date is precise to the hour: Date or Time TBD, or a date
known only to the day, gets none. The wording names the type ("Spacewalk starts in 10 minutes"). When the date moves the phone says so
("Spacewalk moved to ..."), and the reminders move with it. They go through the same scheduler, channels, exact-alarm rule, quiet hours
and restart handling as a Launch's. They are worked out on the phone from the Events the list holds (their own memory, `event_memory`), so
nothing about which Events a person follows reaches the server. A tap opens the Event's page.

The Worker's `event-update` push (docs/push.md) brings a moved date or a webcast going live or ending to a followed Event at once, rather
than at the next list read. "Stream is live" and "Stream ended" for an Event are the Launch ones (#19): once per Stream, only a
non-hidden YouTube Stream alerts, one notification per Event, held back inside quiet hours, tapping opens the Event's page playing that Stream.
Quiet hours and the Visible override look a Launch up by its id, and an Event is never a Launch, so no Event alert is let through for being Visible.

## Counting how late reminders come

With the user's opt-in, each reminder that goes off is counted as on time or by how late it was (under 1 min,
1 to 5, 5 to 30, over 30 min), with nothing about which Launch. See [error-reporting.md](error-reporting.md).

## What can still hold a reminder back

From Android's documentation, not measured here: force-stopping the app removes its alarms until it is
opened again, and some makers' "sleeping apps" or battery settings can stop alarms the system would
otherwise deliver. Neither is something the app can undo.

## Quiet hours

Settings > Quiet hours. On by default, 22:00 to 07:00 in the phone's own time zone (a traveller gets their own night),
with the two times changeable. An alert that would come in the window is held and shown when the window ends:

- **Status, Target time and Stream-live alerts** are held: the app sets an alarm for the end of the window and shows
  the alert then. A restart does not lose it (see below).
- **A reminder** that would come in the window is held too, unless the window ends after liftoff: "T-10 min" at 07:00
  for a launch at 03:00 would only be noise, so it is dropped.
- **The Visible override** (on by default, its own switch): a Launch that is Likely or Possible to be seen from Home,
  by what the phone last read of the list and the thresholds the user's answers have tuned, alerts at once.
- Stream-live alerts follow the same rule (the proposal in #39; nothing else was decided).

## After a restart

A restart, and an update of the app, remove every alarm the app set. `BootReceiver` (BOOT_COMPLETED and
MY_PACKAGE_REPLACED) sets every followed Launch's reminders again from what was last heard of it, as the exact-alarm
permission receiver does, and sets the alarms of held alerts again; a held alert whose time has passed is shown at once.
Force-stopping the app still removes its alarms until it is opened (Android's rule, above).

Checked on the Samsung SM-S928U1 (Android 17) with the fake backend: with the window around now and the override off,
a status change posted nothing and set one alarm for the end of the window (`HeldAlertReceiver`); with the override on
and Home near the pad ("Possibly visible"), the same change posted at once. After `am force-stop` (no alarms left), a
BOOT_COMPLETED broadcast to the app (`am broadcast -f 0x20 -a android.intent.action.BOOT_COMPLETED -p app.rocketjunkie`)
put the reminder and the held-alert alarms back. A real restart was not done: it changes the phone's wireless debugging
port, which only its owner can read.

## Notifications: explaining, asking, and saying they are off (#91)

From Android 13 an alert is silent without leave to show notifications. At the first Follow (or at start-up, for someone who already
follows something and was never asked) the app shows its own sheet first: "Allow notifications so reminders and alerts for the
launches you follow can reach you", with **Continue** and **Maybe later**.

- **Continue** goes on to Android's own question, which is shown once only (`NotificationPermissionPrompt.markAsked`).
- **Maybe later** asks nothing of Android and is asked again at the next Follow added, once more at most (twice in all).
- While something is followed and notifications are off, after the person has had their say (Android was asked, or Maybe later,
  or the phone is older than Android 13), the list shows "Notifications are off. Reminders for the launches you follow will not
  arrive." with an **Open settings** button for the app's notification page in Android. There is no "Not now" for it. It is read
  again each time the app is returned to, so it goes once notifications are allowed.

## Not done yet (#39)

- Doze, with and without the permission to set exact alarms, was measured on 27 Dec. Battery saver and the
  restricted standby bucket were run by an earlier session on 26 Dec; its log is the only record, see
  [results-2026-12-27.md](device-tests/results-2026-12-27.md).
- A second phone from another maker, and a real restart of the test phone.
