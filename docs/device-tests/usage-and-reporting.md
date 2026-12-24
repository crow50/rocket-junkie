# Device test cases: usage events, reporting switch and the main screens

Run on the shared test phone over wireless adb (see [device-testing.md](../device-testing.md) for the lock, the
`scripts/device/phone` verbs and the phone's rules). Each case is a short run of **actions**; every action has what
the screen should do and which **usage event** (Umami) or **crash** (GlitchTip) it should produce, from the list in
[error-reporting.md](../error-reporting.md). A case that finds a difference from this document is a bug or an
improvement to raise as an issue.

## Rules for this suite

- Take the lock first (`PHONE_OWNER=<name> scripts/device/phone claim "<purpose>"`) and release it after.
- `scripts/device/phone install-ci` first, so the phone runs the newest build of `main` (it needs a CI APK that
  was built with the reporting settings, or the switch is missing: that is case A0).
- `scripts/device/phone begin` before the run, `end` after. That clears the app's data, so the run starts as a new
  install does (reporting off, no follows, no Home, no notification permission), and puts the owner's data back.
- **No device location.** The phone keeps location off. Home is set by typing coordinates only
  (28.56, -80.58 is Cape Canaveral).
- Do not change the phone's settings (airplane mode, Wi-Fi, screen timeout, location). Cases that need them are
  marked **manual** and are not run by an agent.
- Events are read on the machine that runs the receivers, read-only, filtered to this phone's model
  (`SM-S928U1`) so the owner's phone and curl tests are not counted:

```bash
docker exec umami-postgres psql -U umami -d umami -At -F ' | ' -c "select to_char(e.created_at at time zone 'UTC','HH24:MI:SS'),
  coalesce(e.event_name,'pageview '||e.url_path) from website_event e where e.created_at >= '<UTC start>'
  and exists (select 1 from event_data d where d.website_event_id=e.event_id and d.data_key='model'
  and d.string_value='SM-S928U1') order by e.created_at"
```

GlitchTip: project `rocket-junkie-android`, `IssueEvent.timestamp` since the same start.
Events can arrive a few seconds late: wait about 4 seconds after an action before reading.

## A. The switch (opt-in)

| ID | Actions | Expect on screen | Expect events |
|---|---|---|---|
| A0 | After `begin`, open the app | A "Settings" (gear) button is at the top of the list; Settings has the "Send crash reports and usage" switch, off | none |
| A1 | Use the app (scroll, open a Launch, go back) with the switch never touched | normal | **none at all**: nothing is sent or queued before opt-in |
| A2 | Tap the info button | a sheet that says what a report holds and does not, then a switch that is **off** | none |
| A3 | Flip the switch on | switch on; sheet stays | `reporting_turned_on` (once) |
| A4 | Close the sheet; scroll the list | list | `screen_list` page view at most once for the list, no repeats while scrolling |
| A5 | Flip the switch off; follow a Launch; open a Launch page; go back | all work | **none** after the switch went off |
| A6 | Flip it on again | switch on | `reporting_turned_on` again |
| A7 | **manual** Switch on, then turn Wi-Fi and mobile data off, use the app, restore the network | app unaffected, no errors, no hang | after the network is back, no events are lost silently or duplicated (record what happens) |

## B. Screens and page views

| ID | Actions | Expect on screen | Expect events |
|---|---|---|---|
| B1 | From the list tap a Launch card | its page: timing, pad, rocket, mission | `/launch` page view |
| B2 | Press Back | the list | `/list` page view |
| B3 | Open another Launch, then a scrub-chain link if one exists | page / page | `/launch` each time, never which Launch |
| B4 | On a Launch page that has a Stream, tap the Watch panel | the player starts (or its error/"Open in YouTube" fallback shows) | **a way to count a stream being started** (see issue). Today: nothing |
| B5 | On the list, tap the "Watch" button of the "Next up" card | the Launch page with the Stream selected | `/watch` page view |
| B6 | From a playing Stream press Home, then reopen the app | picture-in-picture or paused video; app returns where it was | no `app_opened` if back within 5 minutes (same session); `app_opened` if after more than 5 |
| B7 | Rotate or resize is out of scope (screen locked) | | |

## C. Follow

| ID | Actions | Expect on screen | Expect events |
|---|---|---|---|
| C1 | Tap the star of a Launch the first time | Android asks to allow notifications; the star fills after Allow | `followed` |
| C2 | Tap the star again | star empties | `unfollowed` |
| C3 | Follow three different Launches quickly | three filled stars | three `followed` |
| C4 | Follow from a Launch page (not the list) | same | `followed` |
| C5 | Deny the notification permission (fresh run) and follow | the Launch is followed; the app says reminders cannot show (or silently does not) | `followed`; record what the app tells the user |

## D. Home (typed only)

| ID | Actions | Expect on screen | Expect events |
|---|---|---|---|
| D1 | Tap the location button | the "Your location" screen | `/home` page view |
| D2 | Choose "Enter coordinates instead", type 28.56 and -80.58, save | "Location saved"; back on the list with Visibility chips | `home_set` (never where) |
| D3 | Open a Visibility chip's explanation, then close it | a sheet with distance, daylight, cloud cover | none today (a possible metric: see issues) |
| D4 | Clear Home | chips go; "Set your location" prompt returns | `home_cleared` |
| D5 | Type an invalid value (abc) | an error, nothing saved | none |

## E. Theme

| ID | Actions | Expect | Expect events |
|---|---|---|---|
| E1 | Theme button: Light, then Dark, then Match system | the app restyles at once each time | three `theme_changed` |
| E2 | Pick the theme already selected | | no change, and **no** event (record what happens) |

## F. App lifecycle

| ID | Actions | Expect | Expect events |
|---|---|---|---|
| F1 | Press Home, reopen the app from the launcher (warm), once within 5 minutes and once after more than 5 | back where it was | none the first time (same session); `app_opened` the second |
| F2 | Press Home, `adb shell am kill app.rocketjunkie`, reopen (cold; never force-stop, it drops alarms) | the list loads from cache, then updates | `app_opened`, `screen_list` |
| F3 | Press Back on the list | the app closes | none |
| F4 | Open the app after a follow with a reminder due | | `reminder_*` events only if a reminder fired |

## G. Interface checks (no events; record anything off)

| ID | Look at |
|---|---|
| G1 | Header buttons: each has a screen-reader label; their touch targets are at least 48 dp; the icons say what they do |
| G2 | Where the list is on first open (top, with "Next up"?) and after coming back from a Launch |
| G3 | "Updated N min ago" and what it says right after a fresh install |
| G4 | Text that is cut off, overlaps or is unreadable in each theme |
| G5 | The empty and the loading states |
| G6 | The notification permission prompt: when it appears and whether the screen explains it first |

## H. Crash path

| ID | Actions | Expect on screen | Expect events |
|---|---|---|---|
| H1 | After `begin`, switch the reporting on. `adb shell am crash app.rocketjunkie` (a deliberate crash; never force-stop). Reopen the app | the app dies, then opens normally | GlitchTip gets **one** event for the crash **after the reopen**, not before (the SDK keeps the report on the phone, in `cache/sentry/*/outbox`, and sends it at the next start). The event has the exception class and stack, release, environment, and only the `os`, `app` and `device` contexts. **No** message, breadcrumbs, tags, request, modules or extras. The IP is masked by the project |
| H2 | Crash with reporting off | | none, now or after the reopen |

To read an event without printing the IP, take `IssueEvent.data` in the GlitchTip shell and redact any key containing `ip`.

## K. Coordinates form (keyboard)

| ID | Actions | Expect |
|---|---|---|
| K1 | Location, "Enter coordinates instead", tap Latitude | Latitude and Longitude and Save all stay visible above the keyboard |
| K2 | Type 28.56, press the keyboard's action key | focus moves to Longitude, which is fully visible |
| K3 | Type -80.58, press the action key on Longitude | it saves and goes back to the list (the app asks for Done; Samsung's keyboard still labels the key "Next") |

## Not run by an agent

Reminder and "Stream is live" alerts (need the fake backend, see device-testing.md), device location, offline
behaviour, mobile data, and anything that needs a second phone.
