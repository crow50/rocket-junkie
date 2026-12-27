# Plain wording

Every line a person reads in the app (a button, a notice, a note under a graphic, an alert) is written the way a person, or a broadcast graphic,
would say it. EJ's test: **who actually presents information like that?** If nobody would say it out loud, rewrite it.

## Rules

- **Say it short.** A label is a few words ("Simulated flight path"), a notice is one or two short sentences. If it needs a second clause to be safe, cut the clause.
- **No disclaimers.** Do not write "not confirmed", "is inferred", "not live tracking", "these steps follow the plan", "may be inaccurate". Say what it is instead:
  "Simulated flight path", "Times are estimates". The label does the work; a fuller explanation goes behind "Why am I seeing this?".
- **No engineer's words.** No "Derived", "inferred", "asserted", "sourced", "provenance", "state", "target time" (say "liftoff time" or "launch time"), "invocation".
  Those are for the Why sheet and the docs, and even there say them once and plainly.
- **Talk to the person.** "You won't get reminders", "Videos play through YouTube", "Tap a star to unfollow". Not "Reminders for followed launches will not arrive".
- **Name the thing the way they would.** "Event types", "Press events", "Spacewalks", "Dockings". Not LL2's type names or our internal kinds.
- **Buttons are verbs or short choices.** "Watch here", "Open in YouTube instead", "Maybe later", "Undo". Not "Confirm selection".
- **One word for one thing**, everywhere: "Underway now" on the card and the page, "Follow" and "Following", "Home".
- **Numbers and times** as a person reads them: "in 1:12", "9 min later", "T+2m36s" (the T+ clock is what broadcasts show).

## Before you add a line

1. Read it aloud as if you were a launch commentator or a friend looking over the person's shoulder.
2. If it sounds like a legal notice, a log line or a commit message, rewrite it.
3. Put the exact words in the PR description so EJ can read them without opening the app.

## Seen and rewritten (27 Dec 2026)

| Before | After |
|---|---|
| A sketch of the plan, not where the rocket is. | Simulated flight path |
| These steps follow the plan. They are not confirmed. | Simulated timeline. |
| Following the plan and the clock, not live tracking. | Simulated from the launch plan. |
| Watching loads YouTube's player. YouTube (Google) can see your IP address and may store cookies on your phone. | Videos play through YouTube. YouTube can see your IP address and may save cookies on your phone. |
| Allow notifications so reminders and alerts for the launches you follow can reach you. | Get reminders and alerts for the launches you follow. |
| Planned now: Boostback burn | Now: Boostback burn |

The full list of that pass is in the pull request that added this page.
