# Error reporting is opt-in in the app and goes only to our own GlitchTip

The app and the Worker report errors to a GlitchTip the owner runs. Details and limits are in
[docs/error-reporting.md](../error-reporting.md). This does not change [ADR-0002](0002-single-poller-backend-phone-side-alerts.md):
Home and Follows still never leave the phone.

- **Opt-in in the app, owner-enabled in the Worker.** The app sends nothing until the user turns it on, and
  the switch says what a report holds before it is flipped. The Worker has no users to ask; it reports when
  the owner sets its secret.
- **Our own receiver, not a vendor's.** Reports go to a GlitchTip the owner runs, so no third party receives
  them. The cost is that the owner operates it. For phones away from home it would have to be exposed to the
  internet for ingest only, which is not done yet: today it is reachable from the home network only.
- **Class and stack only.** No messages, IDs, location, breadcrumbs or request data. Messages are dropped
  because code can put what it was given into one, and for Home that is where the user lives.
- **Crashes, and a few counts, not behaviour.** Besides crashes the app counts a closed list of events, each a
  fixed name with no value, ID, time or place (so far: whether a reminder came on time or how late it was). They
  answer a question the owner cannot answer from the server, namely how late Android delivers alerts on real
  phones. They ride the same switch, which says so. No sessions, performance traces, screenshots or ANR reports,
  and no screen views or taps.
- **DSNs outside the repository.** The app's is a build property and the Worker's a secret.

## Considered Options

- **A third-party hosted service.** No server to run, but reports (and the user's IP at ingest) go to a company
  we cannot audit. Rejected for an app whose pitch is that our server knows nothing about the user.
- **On by default, with an opt-out.** More reports, but a crash report is data the user did not choose to send.
  Rejected.
- **Keep messages, scrub patterns.** Messages help debugging, but a scrubber cannot know every shape of what a
  message may echo. Rejected for now; revisit if stacks alone prove too thin.

## Consequences

- Fewer reports than opt-out would give, and none from CI builds, which carry no DSN.
- Once the ingest endpoint is public, anyone holding the key can send events to that project, which can be
  rotated in GlitchTip; a rate limit at the edge limits abuse.
- Until then, a phone away from home cannot report. The SDK is meant to keep them and send when the phone is next at home (not tested).
- The counts are not a user count: with no ID, two events cannot be told to be from one phone, on purpose.
- The Android SDK is the first non-Google SDK in the app that talks to a network; the data-safety form for
  Play ([#26](https://github.com/crow50/rocket-junkie/issues/26)) must describe this opt-in.
