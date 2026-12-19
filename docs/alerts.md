# Reminders and alerts on the phone

Per [ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md) the phone schedules its own
reminders for the Launches the user follows. This page is how that behaves on Android, measured on a
Samsung SM-S928U1 running Android 14, where a number is given (see [device-testing.md](device-testing.md)).

## How a reminder is set

One alarm per reminder point (24 h, 1 h and 10 min before the Target time by default), set again at each
refresh of the list and whenever a Launch is followed or unfollowed.

| Permission to set exact alarms | Alarm | When it arrives |
|---|---|---|
| Given (Alarms and reminders, `SCHEDULE_EXACT_ALARM`) | `setExactAndAllowWhileIdle` | **26 ms after its time** (`window=0`, `exactAllowReason=permission`). Android also limits alarms that go off in Doze (about one per 9 minutes per app, from its documentation), so two reminders due together can arrive minutes apart; not measured. |
| Not given | `setAndAllowWhileIdle` | Android chooses, within a window: **`window=+1h`** for reminders 14 to 15 hours ahead. Delivery not measured; it is expected to be about as late as the plain `set` call used before #39 (2 min 8 s late for a reminder due in 3 min). |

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

## Counting how late reminders come

With the user's opt-in, each reminder that goes off is counted as on time or by how late it was (under 1 min,
1 to 5, 5 to 30, over 30 min), with nothing about which Launch. See [error-reporting.md](error-reporting.md).

## What can still hold a reminder back

From Android's documentation, not measured here: force-stopping the app removes its alarms until it is
opened again, and some makers' "sleeping apps" or battery settings can stop alarms the system would
otherwise deliver. Neither is something the app can undo.

## Not done yet (#39)

- Quiet hours and the Visible override.
- Alarms do not survive a reboot until the app is opened again.
- Battery saver and app standby limits are not yet measured. Test plan: follow a Launch due in 15 minutes,
  turn on battery saver (or `adb shell am set-standby-bucket app.rocketjunkie restricted`), put the phone
  down with the screen off, and compare the arrival time with `scripts/device/phone alarms`.
