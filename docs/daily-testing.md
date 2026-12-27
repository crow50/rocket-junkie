# Daily use: what to try, and what is not built yet

For the owner's own phone. File what you find as a GitHub issue (what you did, what you expected, what happened,
and the build shown under Settings > About). The scripted device runs are in [device-testing.md](device-testing.md).

## Install

Install the debug APK from the newest green Android run on a pull request (README.md), or from a run started by hand
with "Run workflow". Updating over the installed one keeps your data.

## Try each day

- **List:** pull to refresh; the "Updated" line is recent. Followed, Next up and Recent make sense for today.
- **Location (#95):** Settings > Location > Enter coordinates. Latitude, Longitude and Save all stay on screen
  with the keyboard up; typing the second number and pressing its action key saves and goes back. (Samsung's keyboard
  calls that key "Next"; it saves.)
- **Weather where you are (#16):** Settings > Weather where you are is off. Turning it on first says what it reveals (your location
  rounded to about 11 km and your phone's address go to the weather service). Then the Visibility sheet shows the forecast cloud
  cover for your area with its source, and "Too cloudy" can settle an estimate. Turning it off deletes the forecast.
- **Visibility chip:** set Home; the chip on a Launch says Likely, Possible or Unlikely; tap it for the numbers. Once the Worker has a
  forecast it also shows "Cloud over the pad" with its source (and MET Norway's credit outside the US).
- **Follow:** star a Launch; the reminders come at 24 h, 1 h and 10 min before.
- **Did you see it? (#20):** about five minutes after a followed, Likely or Possible Launch lifts off, a card asks. It is
  on the list and on the Launch page, and one answer clears both. Didn't asks why; only "Too far or too low" tunes the
  distances. Each answer is kept on the phone with the distance to the pad, the sun's elevation, the sky cover (only if
  "Weather where you are" is on) and the tuning at that moment; nothing of it is sent. Note how long after liftoff it actually appears.
- **Watch (#7):** the Stream picker lists your phone's language first; the Next up and Live now Watch buttons open the
  same Stream as the picker's first.
- **Events (#28):** once the Worker has fetched some (docking, spacewalk, landing and the like), the list shows them beside the
  launches, in time order, with their type, a Stream marker or "Stream not yet posted", and "Live now" while a webcast is on. Below
  the Followed chip are Launches and Events chips: Launches on shows only launches, Events on only events (and a Press events chip
  appears), neither shows both. Followed shows the events you follow, with the launches you follow. Tapping any event opens its page (#29): the type and name, a countdown (or
  "Underway now"), Watch (the same player and picker as a launch, your language first) or "Stream not yet posted", the
  launch it is about, duration, place, description, pages to read, and "where this came from". A page you opened before opens offline. An event
  whose webcast is live also appears in the Live now strip; tapping it opens its page already playing that stream. Follow an event with the star at the top right of its page (#116): you get a reminder
  1 hour and 10 minutes before it starts ("Spacewalk starts in 10 minutes", the type as the Worker gives it), and an alert if its date moves; a
  tap opens the event's page. No reminder for an event with no date, no time, or a date known only to the day, or one that has started. Quiet
  hours hold them like launch alerts. When the Worker says a followed event's date moved, or its webcast went live or ended, you get the alert at once ("Stream is live") and a tap opens
  the event's page, playing that stream; this needs a real event, so it is only seen when one happens (spacewalks are the likeliest).
- **Flight tracker (#55):** when the spotlight Launch is within 40 minutes before liftoff to 15 minutes after, and its time is known to the minute, the card shows "Planned now: <step> (T-10m)", "Next: <step> in 4:12", and "Following the plan and the clock, not live tracking." with its own Why. From T-0, if the Launch is not yet In Flight, it says "Liftoff not confirmed" in amber and the card keeps the Launch. A hold, a scrub or a Launch with no timeline shows none. While it is in the window the list refreshes about every 45 seconds. Needs a Launch with a timeline (most get one at their next detailed lookup).
- **Mission clock (#198):** a launch that is In Flight and has no live stream shows, on the spotlight card, a big "T+00:04:12" that ticks, and under it the planned steps rolling past: the one before the current (dimmed), the current (bold), and the next four, each "T+2m36s Boostback burn · planned", the next with "in 1:12". Under them: "These steps follow the plan. They are not confirmed." With no timeline it is the clock and "Times are estimates." A launch with a live stream keeps its Watch button instead; one that has succeeded shows none. It has its own Why.
- **Underway and the strip (#201):** an event under way says "Underway now" on its card and row, as on its page. An item in the Live now strip (a launch or event with a stream that is live) is not also the big spotlight card: the card is the next thing to come, and the live item keeps its row below.
- **Event types (#200):** next to the Events chip there is an "Event types" chip. It opens a sheet with All and a checkbox for each kind of event the data has (Spacewalks, Dockings, Landings, Press events, Tests, Other). Every kind is ticked to start with except Press events, which are one tick away (they used to need a sub-chip); a first view is not narrowed by anything you did not choose, so the chip is not ticked until you change something. Unticking a kind hides its events everywhere in the list and from the spotlight, and the chip then reads "Event types (4 of 5)"; the last one on cannot be turned off. The choice is kept between visits.
- **Ascent sketch (#199):** under the mission clock's T+ time, a curve with a dot that moves along it in step with the clock and rests at the end when the plan's last ascent step (within the first quarter hour) has passed. Under it: "A sketch of the plan, not where the rocket is." With no plan there is no sketch.
- **Landing sky (#16):** on a launch page whose booster lands on land (a landing zone, Starbase), the landing card says "Cloud over the landing site: NN% (forecast by ... for ...)"; at the launch site itself it says so and gives no second reading. A drone-ship landing shows none.
- **Pictures from NASA (#31):** on the page of a Launch or Event NASA is involved in (a Crew mission, a cargo run to the station, an Artemis
  step), a "From NASA" strip of pictures appears, each with "Image: NASA/<photographer>" under it and the line that NASA does not endorse
  Rocket Junkie. Tap one: it opens full size, its credit opens its page in NASA's library, and "Why am I seeing this?" says it is our
  match by name and date, with the keyword, the window and the credit. A Starlink Launch has none, and then there is no section at all.
  The Worker looks for pictures when a Launch is within 14 days, the day before, and daily for a week after.
- **Third-party streams (#9):** needs the YouTube key set on the Worker. For a SpaceX launch within a day or so, its page can list a stream from Spaceflight Now or NASASpaceflight
  labelled "Third-party · matched by us", and "Why am I seeing this?" says which rule matched it and on what. The list never shows these streams; only the Launch page and Watch do.
  A launch whose broadcast does not name it (or whose time is not in the broadcast's window) simply has none.
- **The ad (#21):** a debug build shows Google's sample ad, marked "Ad", after the third row of Next up (the spotlight counts as the first), and nowhere else: not on a Launch page, an Event page or Watch. Fewer than three
  rows in Next up: no ad. A first start in the EEA (or a debug build set to it, docs/ads.md) shows Google's consent form before any ad, and Settings has "Your privacy choices" for everyone (Google's form in the EEA, Android's ad settings elsewhere, none for a Supporter). Never tap a live ad of our own.
- **Theme (#83):** Settings > Theme; picking the one already selected does nothing.
- **Back, and the system bars:** back from a Launch page and from a sheet; nothing sits under the status or navigation bar.

## Not built yet

- Landing sites' weather (#16) for a drone ship: it moves and has no coordinates, so it has none; a landing zone on land has it.
- Quiet hours and battery-saver measurements for alerts (#39); a real event alert on your phone (#116: built, never seen); alerts only when the app is in the background (#106).
- "Did you see it?": the opt-in share switch (rest of #20; the context kept with each answer is built, and is only on the phone).
- Pictures from LL2 and mission patches (#30), live Earth-view streams (later part of #31), and the Launch page's planned timeline (#107)
  and reworked Landing card and Read up (#98, waiting on your answers there).
- A flight tracker (#55) and a start-to-finish stage tracking (#117).
- The Supporter pack (#22), the privacy policy and store listing (#26), the Play release (#27).
- More usage counts (#87, waiting on your decision) and a separate Umami site for debug builds (#88).
- Not fixed: the `phone tap` near the bottom edge (second half of #86), Remove Home having no confirm (#89), the wait
  for the phone's location (#92), and the notification-permission explanation (#91).
