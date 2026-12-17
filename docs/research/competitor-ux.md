# Competitor UX review: launch tracker apps

Desk research from store listings, project pages and the reviews they show, gathered on 2026-12-17, followed the same day by a review on a real Android phone (see [Phone review](#phone-review-dec-17)). Listing facts were read from the pages linked below (some through stored copies dated October to December 2026), so ratings and prices drift. Review quotes are a handful of visible reviews per store page, not a survey.

What this builds on: design D and its mock-ups (#53, PR 56, branch prototype/53-ui-mockups), the Launch page (#12), Watch (#13), the Live now strip (#14), Home and Visibility (#15), Follow (#18), reminders (#38) and the flight tracker plan (#55). No earlier competitor research was found in the repo, issues or PRs.

## The apps

### On Android (installable later)

| App | Who | Rating | Money | What stands out |
| --- | --- | --- | --- | --- |
| [Next Spaceflight](https://play.google.com/store/apps/details?id=com.nextspaceflight.android.nextspaceflight) | NASASpaceflight | 4.8 (about 17K), 500K+ | Free, ad free | 3D launch simulation and live playback (position, speed, altitude), pad satellite maps with a pad manifest and viewing info, launch weather, status-change alerts, filters by location and agency, local pad time, Starbase road closures. Tabs: Home, Launches, Vehicles. |
| [Space Launch Now](https://chrome-stats.com/d/me.calebjones.spacelaunchnow) ([iOS](https://apps.apple.com/us/app/id1399715731)) | Caleb Jones, on Launch Library | 4.77 (about 14K), about 300K | Free with ads; Pro $2.99/mo or $19.99/yr, lifetime $49.99 (iOS listing) | Alerts filtered by agency and location, mute Starlink, search, history, vehicle pages, day/night theme. The old Android codebase was [archived in April 2026](https://www.github.com/ItsCalebJones/SpaceLaunchNow-Android) and replaced by a Kotlin Multiplatform app (Android, Wear OS, iOS). |
| [Go4Liftoff](https://www.appbrain.com/app/go4liftoff-rocket-launches/com.go4liftoff.go4liftoffapplication) | JRascagneres | 4.3 (about 130), 10K+ | Free with ads; supporter plan removes ads, adds payload orbit tracking | Step-by-step flight timeline, ISS tracker, pad weather, alerts filtered by provider or location, home screen widget, dark and light. |
| [Rock It!](https://github.com/xarantolus/rockit) | open source (MIT) | n/a (F-Droid, APK) | Free | Launch Library 2 and Spaceflight News, subscribe to single launches, offline cache for a few days, countdown in local time. Small and plain; a useful baseline for an LL2 client. |

### iOS only (study from store screenshots; cannot go on the Android phone)

| App | Rating | Money | What stands out |
| --- | --- | --- | --- |
| [Launchy](https://apps.apple.com/app/id6758246000) | new (1 rating) | Free core; Launch Director $6.99/mo or $49.99/yr | Closest to Rocket Junkie's idea. Visibility from your location with direction, peak elevation, cloud cover and viewing times; an alert when a launch rises above your horizon; Lock Screen and Dynamic Island countdowns; a launch console with mission clock, sequence timeline and in-app webcasts; a "Launch Passport" log of launches watched online, seen in the sky, or seen in person. |
| [T-Minus](https://apps.apple.com/us/app/id1496516813) | 4.7 (908) | Free with ads; premium $1.99 to $3.49/mo | Alerts at 24 h, 1 h and 10 min, per-launch subscriptions, home and Lock Screen countdown widgets, in-app video with picture-in-picture, FlightClub telemetry links, watch app with a compass to the pad. |
| [Supercluster](https://apps.apple.com/us/app/supercluster/id1500045135) | 4.4 (191) | Free | In-app streams, deep astronaut and station data, ISS pass alerts with a compass and "best pass" alerts. Reviewers mention viewing spots. |
| [Space Launch Schedule](https://apps.apple.com/us/app/id1024681892) | 3.8 (165) | Free with ads; Patreon removes ads | Add to calendar, alerts when date or time changes, alerts by location, best places to watch, filters by site and agency, 12/24 h, font size. |
| [Space Coast Launches](https://apps.apple.com/us/app/id6449440459) | 2.3 (235) | Free, no ads | Brevard County's official app: Cape and KSC only, in-app stream, map of viewing spots, AR compass to the pad. Check whether an Android version exists. |
| [Rocketwatchr](https://apps.apple.com/us/app/rocketwatchr/id1544637294) | 4.6 (88) | Free with ads; $6.99 removes ads | Alerts at 1 day, 30 min and 5 min, plus delay, cancel and outcome alerts, each switchable. |

Also seen, not reviewed: LaunchX, OrbitQ, Spacian, Rocketry, Pocket Rocket, XLaunch, SpaceXNow (Android, SpaceX only), Launch Console (the app Space Coast Launches reviewers miss).

## What reviewers say

**Praise**
- One place for everything, accurate times, delay reasons. ("Great info all in 1 place", Space Launch Now; "extremely up-to-date", Next Spaceflight.)
- Being kept informed during a delay. ("Kept me informed" during a weather delay, Space Launch Now.)
- Built-in live video without hunting for it (Space Coast Launches, T-Minus).
- No clutter and no ads (Space Coast Launches, T-Minus).

**Complaints, most common first**
1. **Alerts that are late, missing or ignore settings.** The clear number one across apps. "the notifications haven't worked properly for years"; alerts for every launch "regardless of settings"; alerts that arrive after the launch (Space Launch Now). "doesn't always notify me", arrives after the event (Next Spaceflight). "Imminent" alerts one to two hours early (Space Coast Launches).
2. **A countdown that lies at T-0.** The countdown resets without saying whether it launched (Space Launch Now). The countdown moved on while status stayed on "Hold", and the reviewer missed Artemis (Next Spaceflight).
3. **No way to see only my area.** "there is no filter to choose just Cape Canaveral" and missed "eight launches maybe 10" (Supercluster); "Cannot choose cape Canaveral only" from someone who watches from their yard (Rocketwatchr); a US-only filter still showed New Zealand (Space Launch Now).
4. **Widgets that go stale.** Requests for a widget that updates at least daily without opening the app, and one that shows only favourites (Next Spaceflight). Widgets and dark mode requested for years (Supercluster).
5. **Ads that do not fit.** Suggestive ads in a 4+ app (Space Launch Now); "ad-heavy" given as the reason to switch (T-Minus).
6. **Crashes, lag, blank screens** (Supercluster, Go4Liftoff, Space Launch Schedule).
7. **Accessibility and clutter.** A VoiceOver user says the redesigned home tab works worse, and the launch timeline adds clutter; asks for a toggle (Next Spaceflight).
8. **Small asks:** direction of travel after launch (Rocketwatchr), links in the default browser, not Chrome (Next Spaceflight), a compass that points the right way (Space Coast Launches).

## Where Rocket Junkie stands

| Theme | Others | Rocket Junkie |
| --- | --- | --- |
| Stream inside the app with PiP | T-Minus, Supercluster, Space Coast Launches, Launchy. Next Spaceflight links out. | Done (#13), with an "Open in YouTube" fallback and LL2's own labels. |
| Honest status at T-0 | Two of the biggest apps get this wrong in reviews. | Overdue as its own state, scrub chain, data freshness, and #55's amber "Liftoff not confirmed". A real strength; keep it loud. |
| Where data came from | Nobody shows it. | "Where this came from" on every item. Unique. |
| Visibility from home | Only Launchy (direction, elevation, clouds, times). Others offer viewing spots near the pad. | Likely / Possible / Unlikely chip (#15) and auto-follow (#18). No direction, timing or clouds yet (#16). |
| Alert timing choices | 24 h / 1 h / 10 min (T-Minus), 1 d / 30 min / 5 min (Rocketwatchr), plus change and outcome alerts. | 24 h and about 1 h, webcast live and end, time and status changes (#38). Stream-live (#19) and push (#17) not built; reliability is #39. |
| Area filter | Agency and location filters, often leaky. | Follow and auto-follow, but no pad or region filter on the list. |
| Widget and lock-screen countdown | T-Minus, Launchy, Go4Liftoff, Next Spaceflight. | Planned in ADR-0001, not filed. |
| Flight timeline | Next Spaceflight, Go4Liftoff, Launchy. | Planned (#55). |
| Pad weather | Next Spaceflight, Go4Liftoff, Launchy. | Home cloud cover only (#16). |
| Ads | Most are ad-supported; ad content draws complaints. | AdMob on list screens (#21) with a $1.99 removal (#22). |

## UX ideas for Rocket Junkie, ranked

Ranked by how often the problem shows up in reviews, how well it fits what Rocket Junkie already has, and cost.

1. **Make alerts visibly trustworthy.** Every competitor is marked down for alerts. On a followed Launch's page, show which alerts are set and when they will fire ("Alerts: 24 h before, 1 h before, when the stream goes live"), and a one-tap check for what can block them (notifications off, exact alarms denied, battery optimisation). Say plainly when an alert moved because the target time moved. Pairs with #39 and #38.
2. **Tell people where and when to look.** Extend the Visibility chip with the compass direction from Home to the Pad, a rough "look low in the east-northeast from about T+1:30" line, and a note when it is a twilight launch (the plume is the show). Launchy is the only app doing this, and Florida news sites publish per-launch "seconds after liftoff" visibility maps because people want it. The bearing needs no new data. Later, a "rises above your horizon" alert.
3. **A Visible from Home filter.** One chip on the list: Launches whose Visibility is Likely or Possible. This answers the Cape-only requests without a pad picker, and reuses #15 and #18. A plain pad filter can follow.
4. **A countdown widget that keeps itself fresh,** with an option to show only followed Launches. In the last hour, an ongoing notification with a live chronometer is Android's version of a Live Activity. Already promised in ADR-0001; worth filing.
5. **Keep T-0 honest everywhere.** Wherever a countdown is shown (list, spotlight, widget, notification), at zero it switches to "Liftoff not confirmed · checked 2 min ago", never to a reset or a new countdown. This is where Next Spaceflight and Space Launch Now lose people.
6. **A flight timeline that can be folded away** (#55), readable by TalkBack as a list of events and times, with the 3D or tracker view optional. Answers the clutter and accessibility complaint before it happens.
7. **Add to calendar** from the Launch page, using the window, not just T-0. Cheap and asked for.
8. **"Did you see it?" as a log** (#20). Launchy turns it into a passport of launches watched online, seen in the sky or in person. The same prompt can tune Visibility and give people a record.
9. **Ads that cannot embarrass.** If #21 goes ahead: maximum ad content rating G, list screens only, never on the Launch page, the player or near the countdown.

Not recommended yet: AR compass (Space Coast Launches reviewers say theirs points the wrong way; a plain bearing is safer), astronaut databases, collectible cards, news feeds. They dilute "everything to watch a launch in one place".

## Checklist for the on-phone session

Install from Play on the spare Google account: **Next Spaceflight**, **Space Launch Now** (the new multiplatform build), **Go4Liftoff**. **Rock It!** comes from F-Droid or an APK, which needs "install unknown apps" for one app; ask EJ first. If Play has an Android **Space Coast Launches** or **Space Launch Schedule**, add them. Skip Supercluster, Launchy, T-Minus and Rocketwatchr (iOS only); use their store screenshots.

For each app, capture a screenshot and a layout dump (uiautomator) of each step, and note taps and time:

1. **First run:** every onboarding screen and permission prompt, in order (notifications, location, exact alarms, battery). What is asked before showing any value?
2. **Launch list:** top of the list and one scroll down. How is the next launch featured? How are Time TBD and Date TBD shown? Status colours?
3. **Launch page** for the next Florida launch: order of sections, where the stream is, how the window and precision are worded, weather, pad map, timeline.
4. **Taps from opening the app to a playing stream** for the next launch. Does it play in the app? Is there PiP?
5. **Notification settings:** every option, lead times, per-launch vs global, filters by agency or pad, and quiet hours.
6. **Filters:** can you show only Cape Canaveral or only launches visible from home? Does the filter also apply to alerts?
7. **Viewing help:** anything on where to watch, direction, visibility from home, viewing spots.
8. **Widgets:** add each size, screenshot, check again a few hours later without opening the app (does it go stale?).
9. **At and after T-0** for a launch that happens during the session: what the countdown shows, whether status lags, what changes after liftoff.
10. **Dark mode and font size:** switch the phone to dark and largest font; screenshot list and Launch page.
11. **TalkBack:** swipe through the list and the Launch page; note what is read and anything unlabeled.
12. **Ads:** where they appear, how large, whether any sit near the stream or countdown.
13. **Offline:** airplane mode, reopen; what still works.

Then the same steps on Rocket Junkie, so the comparison is like for like.

## Phone review (Dec 17)

The session that did the testing installed five rival apps on a Samsung Galaxy S24 Ultra (Android 14) over adb, walked through them, then did the same with the installed Rocket Junkie build. The reference Launch was the Dec 19 Falcon 9 (Amazon Leo LF-04), whose stream was not live yet. The four proposed screens and a side-by-side table are in a [design canvas](https://claude.ai/artifact/KQqECzYwTkexbLY4zCV2cj) that is private to the owner.

### What each app did

**Next Spaceflight 4.3.0**

- First run: one notification prompt, then the list.
- List: three photo cards with a relative time ("1 day, 18 hours"); upcoming cards carry no status word.
- Launch page: liftoff time, window bar, folded timeline, stream button, flight simulation, article, mission, rocket, agency, booster, pad map with the direction of flight ("Launching Northeast"), stats.
- Watching: leaves for the YouTube app. A picker offers official, NASASpaceflight and 24/7 streams.
- Alerts: a bell per Launch (time and status changes); global 1 day, 1 hour and 10 minutes, livestream only, filters by location and agency, custom sounds.
- List filters: date, favourite locations and agencies, recoveries only, suborbital only, TBD. Nothing for visibility from home.
- Offline: shows the cached list without saying it is offline. No ads seen. Has a widget.

**Space Launch Now 5.55.0**

- First run: welcome, notification ask, full-screen paywall, then a second offer sheet over the home screen.
- List: large next-launch card with a ticking countdown and status pill, then stats and history.
- Launch page: countdown, window bar, player in the app, other videos with publisher, timeline, FlightClub link, update notes with source links.
- Watching: plays in the app; no picture-in-picture seen on leaving.
- Alerts: follow all, or pick providers and locations. 24 hours and 10 minutes are on; 1 hour, 1 minute and time changes are greyed out in a section marked Premium.
- Schedule filters say that they do not change the home screen or notifications.
- Offline: "API Request Error" replaces the next launch. Ads: a banner on the screens seen (empty at times), plus a large ad between the details and the video. Has two widgets.

**Go4Liftoff 5.6.0**

- First run: a ten-screen tour including a notification ask and a supporter offer.
- List: next-launch card, daily briefing, upcoming cards with a favourite heart and booster flight badges. A time known to the hour reads "~12:10 PM".
- Launch page: countdown, window opens / NET / closes, timeline with a T-minus or relative-to-now switch, videos labelled official or unofficial with language, mission, provider, vehicle, core, pad (weather is paid).
- Watching: plays in the app; no picture-in-picture seen.
- Alerts: 24 hours, 1 hour, 10 and 5 minutes; status and webcast-live switches; provider and location filters; space station pass alerts.
- List filters: presets for Florida, SpaceX, crewed and heavy lift, plus custom ones.
- Offline: empty placeholders. Ads: a banner on every screen seen, Settings included. Has a widget.

**Space Coast Launches 1.0.42** (`com.visitspacecoast.app`)

- Cape Canaveral and Kennedy only. Entries with status TBD show no date at all. No countdown.
- Launch page: mission, info and past-launch tabs; the Watch button was greyed out.
- Viewing: a Google My Maps layer of viewing spots, and a tourism web page. The compass shows only a permission notice without location.
- Offline: shows the cached list without saying so. No ads seen. No widget.

**Rock It! 1.7.1** (the developer's GitHub release)

- Opens on past launches; upcoming ones are below.
- Launch page: countdown, a "Receive notifications" box that says when they fire (1 hour, 15 and 5 minutes, plus updates) and warns that without the exact-alarm permission they can be up to an hour late, then mission, info, rocket, booster, pad map, timeline, update notes.
- Offline: shows the cached list without saying so. No ads seen. Has a widget.

**Rocket Junkie (installed build from `main`)**

- First run was not repeated, because the install already had data.
- Launch page played the stream in the app and kept a picture-in-picture window on leaving.
- With Home set to a point in Orlando, nearly every row carried an "Unlikely visible" chip.
- Offline: shows the cached list, says it is offline, and gives the age of the data. No widget, timeline or booster details in this build.

### Corrections to the desk research above

- Rocket Junkie is not the only app that shows a source: Space Launch Now and Rock It link sources on their update notes. Provenance on every item is still unique among those tried.
- Rock It! is not on the main F-Droid store. It ships from the developer's GitHub releases or the developer's own F-Droid repo.
- Space Coast Launches does exist for Android.

### Proposed changes

- **Say where to look.** Give a direction and the distance to the Pad, such as "look east" from Orlando, where the Cape is due east. None of the rivals tried showed a visibility estimate for the user's own location, so this is open ground. Adds to idea 2 above.
- **Say what Follow will do.** List each alert time and what could delay it, as Rock It does. Adds to idea 1.
- **Less noise.** Show the Visibility chip only when a Launch may be visible, and group the ten "Read up" rows.
- **Honest countdowns.** "About 12 PM" when only the hour is known, and "Liftoff not confirmed" at zero. Adds to idea 5.
- **A home screen widget.** Four of the five rivals have one. Idea 4.

### Problems found in Rocket Junkie

- **Follow sends no alerts** on the installed build (from the code and PR 66, which adds them for #38; not observed by waiting for one).
- **False precision.** A Long March launch known only to the hour showed 12:10 PM and a countdown in seconds.
- **Weak stream choice.** For Saturday's Falcon 9 the only playable Stream offered was an unofficial re-stream.
- **Watch button contrast.** White text on the orange button is about 2.6 to 1, below the 4.5 to 1 that WCAG asks for normal text.

### Worth keeping

- Picture-in-picture: of the three in-app players tried (Space Launch Now, Go4Liftoff, Rocket Junkie), only Rocket Junkie kept a window on leaving. All were on a stream that was not live yet.
- It says clearly when it is offline.

### Not tested

Behaviour at liftoff, widgets going stale (only that they exist was checked), TalkBack, large text in the rival apps, light theme, time taken per step, and paid or location-based features. Rival apps were not given the phone's location.
