# Testing on the phone

Unit tests cannot show that a notification arrives, what Android does to an alarm, or how a screen looks.
Those are checked on a dedicated Android test phone over wireless adb, with `scripts/device/phone`.

## Once per computer

1. Install `adb`, and have `gh` logged in.
2. On the phone, open **Developer options > Wireless debugging > Pair device with pairing code**, then
   `adb pair <ip>:<popup-port> <code>`. Pairing lasts.
3. `scripts/device/phone connect <ip:port>`, using the **IP address & Port** on the main Wireless debugging
   screen. It is remembered in `~/.config/android-test-phone/serial`, outside the repository. The port
   changes after a reboot or a toggle: if it stops connecting, ask the owner for the new one.

## Sharing the phone

Several agent sessions, from different projects, use the one phone. **The lock is the authority.** Nobody has
to answer you before you take it, and you do not have to wait for anyone who is not holding it.

1. **Look.** `scripts/device/phone status` says whether the lock is held, by whom, and when it expires.
2. **No lock: take it now.** Do not wait for other sessions to reply.
   ```bash
   export PHONE_OWNER=<session name>
   scripts/device/phone claim "what you are testing" [minutes]    # minutes defaults to 120
   ```
   It writes who holds the phone, what for, and **until when**, in `~/claude-workspace/.phone-lock/owner`.
3. **Tell the others once.** List the local sessions and send one message saying what you are testing and until
   when. Do not wait for replies: a session that had the phone would already hold the lock.
4. **A lock is held: wait.** Do not remove it. It clears when the holder runs `release`, or it **expires** at its
   `until` time (a lock made without one expires two hours after it was made). `claim` takes over an expired lock
   and says so. If you need the phone sooner, ask the holder.
5. **Keep it only as long as you need it.** Running `claim` again as the holder extends the time. Run
   `scripts/device/phone release` as soon as you are done, and tell anyone who is waiting.

The lock is the directory `~/claude-workspace/.phone-lock`, taken with `mkdir`, so a project without this script
can use it too: after `mkdir`, write four lines into `owner`: the holder's name, what for, `since <time>` and
`until <time>` (ISO 8601). Never remove another session's lock before it has expired.

Why: on 2026-12-22 a session waited for every other session to answer before it took the phone, two never did,
and it missed the launch it was there to test. A lock that is free is free.

## Rules

- A debug build, which is what runs on the test phone, sends its usage events (when reporting is on) to the **debug Umami site**, never the live one (#88). A run adds noise there only.
- The phone locks itself after 30 seconds: run `scripts/device/phone wake` before a step that needs the screen.
  `wake` swipes only while the lock screen is showing, so it is safe to call before every step.
  Do not change its screen timeout or any other setting; if a step needs one, note the old value first and put it back.
- Keep to the app under test. Add no accounts to the phone.
- Location stays off unless the owner agrees; do not accept Google's location accuracy for them.
- Do not force-stop the app while testing alarms: Android drops them.

## A run

```bash
scripts/device/phone connect
scripts/device/phone install-ci          # CI's APK for HEAD, reading the real backend
scripts/device/phone begin               # saves the app's data, then clears it
...
scripts/device/phone end                 # puts the data back
```

`ui`, `tap "<text>"` (it scrolls the list up first when the label's centre is in the bottom 8% of the screen, where a tap can miss), `shot <name>` (into `app/build/device/`), `alarms`, `notifications` and `log` drive
and observe. Run `scripts/device/phone help` for the list.

## Alerts

Alerts come from changes in launch data, so this needs a build pointed at a fake backend on this computer,
reached through `adb reverse`. Only debug builds allow plain HTTP, and only to `127.0.0.1`.

```bash
scripts/device/fake_backend.py serve &            # keep it running
scripts/device/phone install-fake                 # builds here, installs, and sets up adb reverse
scripts/device/phone begin
scripts/device/fake_backend.py go --in 13         # the 10 minute reminder is due 3 minutes from now
scripts/device/phone start
```

| Step | Do | Expect |
|---|---|---|
| Permission | `tap "Follow Device Test 1"` | Android asks to allow notifications; tap "Allow" |
| Reminder set | `alarms` | one alarm, for the 10 minute point only |
| Reminder | wait, then `notifications` | "T-10 min" on the `reminders` channel. Alarms are inexact: note how late |
| Status | `fake_backend.py hold`, `refresh` | "Status: On Hold (was Go for Launch)" |
| Time | `fake_backend.py move --by 60`, `refresh` | "Target time moved to ..." |
| Flight tracker | `fake_backend.py go --in -1`, `refresh` (or `inflight --ago 4` for a launch already in flight) | Tracker card: "Now: ..." / "Next: ...", mission clock and "Simulated flight path" |
| Events | `fake_backend.py events`, `refresh` (`--stream` gives the live one a stream, `--ship` lets a launch land a ship) | Five events on the Events tab; Press events stay unticked until chosen |
| Scrub | `fake_backend.py scrub --in 1440`, `refresh` | "Status: Scrubbed, inferred by us (was On Hold)" |
| Tap | `shade`, then `tap "<the alert's text>"` | that Launch's page opens |
| Cold tap | swipe the app from Recents, tap an alert, go home, open the app by its icon | still one copy of the app |
| Late notice | follow a Launch with exact alarms off | "Reminders can be late" on the list; `alarms` shows `window=+1h0m0s0ms` |
| Later | tap "Not now" | the notice goes; the bell at the top ("Allow exact reminders") opens the same screen, and goes once the permission is on |
| Exact | tap the notice, turn on the switch, **leave the screen** (Back or Home) | `appops get app.rocketjunkie SCHEDULE_EXACT_ALARM` says `allow`; with the app closed, `alarms` shows `window=0` within a second and `adb logcat -s ExactAlarmReceiver` two lines |
| Revoked | turn it off and leave the screen | `alarms` shows none until the app is opened; then `window=+1h` and the notice returns |
| Exact delivery | `go --in 13`, follow, wait | the reminder is posted within a second of its time (`dumpsys notification --noredact`, `mCreationTimeMs`) |
| Did you see it | with Home set near the pad (28.56, -80.58), `fake_backend.py flown`, follow "Device Test 1" | "Did you see Device Test 1?" five minutes after its time, on the list and on its page, with Saw it, Didn't, Skip; Didn't asks "What got in the way?" (Clouds, Too far or too low, Wasn't looking) and only too far narrows the distances; Saw it removes it, and the chip on "Device Test 2" explains "Distances tuned from what you saw: 5% wider." with a reset |
| App closed | `go --in 12`, follow, swipe the app from Recents, wait | the reminder still arrives |
| Unfollow | follow the next try, unfollow it, `alarms` | no alarms |

Then `adb reverse --remove tcp:8787`, `scripts/device/phone end`, `install-ci` to put CI's build back, and
`release`.

`dumpsys alarm` shows each alarm's `window=`, the most Android may delay it (see [alerts.md](alerts.md)). Seen with the plain `set` call on Android 14: about 2
minutes for a reminder due in 3, 42 minutes for one due in an hour, and a full hour for one due a day later.

Before Android 12 (API 26 to 30) exact alarms need no permission, and the notice never appears. The phone in use
runs Android 17 (it ran 14 until 2026-12-17), so those versions are covered by unit tests only.

On this phone the Alarms and reminders switch changes the permission only when the screen is left, so
`appops get` and the alarms look unchanged until then. The system screen is opened without the app by
`adb shell am start -a android.settings.REQUEST_SCHEDULE_EXACT_ALARM -d package:app.rocketjunkie`.
