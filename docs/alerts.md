# Reminders and alerts on the phone

Per [ADR-0002](adr/0002-single-poller-backend-phone-side-alerts.md) the phone schedules its own
reminders for the Launches the user follows. This page is how that behaves on Android, checked on a
Samsung SM-S928U1 running Android 14 (see [device-testing.md](device-testing.md)).

## How a reminder is set

One alarm per reminder point (24 h, 1 h and 10 min before the Target time by default), set again at each
refresh of the list and whenever a Launch is followed or unfollowed.

| Leave to set exact alarms | Alarm | When it arrives |
|---|---|---|
| Given (Alarms and reminders, `SCHEDULE_EXACT_ALARM`) | `setExactAndAllowWhileIdle` | at its time. Not yet measured on the phone. |
| Not given | `setAndAllowWhileIdle` | Android chooses, within a window. Not yet measured for this call. |

The plain `set` call used before #39 was measured: up to 2 min late for a reminder due in 3 min, 42 min
for one due in an hour, and **1 h for one due a day ahead**. The fallback is expected to be no better.
Read each alarm's `window=` with `scripts/device/phone alarms`.

The app never assumes leave. The user gives it on the system screen the list's "Reminders can be late"
notice opens, and "Not now" hides the notice for good. Leave is read again each time the app is returned
to, and each refresh sets every pending reminder again, so one set before leave was given becomes exact at
the next refresh. If leave is taken away, Android removes the exact alarms and the next refresh sets
inexact ones.

The permission is a special one that Google Play expects an app to justify in its listing (#26, #27).

## Not done yet (#39)

- Quiet hours and the Visible override.
- Alarms do not survive a reboot until the app is opened again.
- Battery saver and app standby limits are not yet measured. Test plan: follow a Launch due in 15 minutes,
  turn on battery saver (or `adb shell am set-standby-bucket app.rocketjunkie restricted`), put the phone
  down with the screen off, and compare the arrival time with `scripts/device/phone alarms`.
