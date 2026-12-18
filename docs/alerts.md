# Reminders and alerts on the phone

Per [ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md) the phone schedules its own
reminders for the Launches the user follows. This page is how that behaves on Android, measured on a
Samsung SM-S928U1 running Android 14, where a number is given (see [device-testing.md](device-testing.md)).

## How a reminder is set

One alarm per reminder point (24 h, 1 h and 10 min before the Target time by default), set again at each
refresh of the list and whenever a Launch is followed or unfollowed.

| Permission to set exact alarms | Alarm | When it arrives |
|---|---|---|
| Given (Alarms and reminders, `SCHEDULE_EXACT_ALARM`) | `setExactAndAllowWhileIdle` | At its time, within Android's limit on alarms that go off in Doze (about one per 9 minutes per app, from Android's documentation), so two reminders due together can arrive minutes apart. Not yet measured on the phone. |
| Not given | `setAndAllowWhileIdle` | Android chooses, within a window. Not yet measured for this call. |

The plain `set` call used before #39 was measured: up to 2 min late for a reminder due in 3 min, 42 min
for one due in an hour, and **1 h for one due a day ahead**. The fallback is expected to be no better.
Read each alarm's `window=` with `scripts/device/phone alarms`.

The app never assumes the permission. The user gives it on the system screen the list's "Reminders can be late"
notice opens, and "Not now" hides the notice for good. The permission is read again each time the app is
returned to. Each refresh sets every pending reminder again, and the system tells the app when the
permission is given, which sets them again from the saved list at once, so reminders set before it
became exact.

Taking the permission away is not announced to the app. Android removes its exact alarms, so reminders
are lost until the app is next opened, which sets inexact ones. A user who turns it off should know.

The permission is a special one that Google Play expects an app to justify in its listing (#26, #27).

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
