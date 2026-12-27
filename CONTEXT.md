# Rocket Junkie

An Android app that puts everything needed to watch a rocket launch or other space event in one place — live stream, status, reference links, imagery — so the viewer never has to cross-check separate apps and sites.

## Language

**Launch**:
One try at lifting a rocket off, with a target time, a pad, and a status. The central thing the app is about. Each try is its own Launch; a retry after a scrub is a new Launch that refers back to the scrubbed one.

**Scrubbed**:
The status of a Launch whose try was called off before liftoff. It stays visible and is referenced by the next try. Distinct from a delay, which only moves the target time before the try is under way, or by a short recycle within it.

**Overdue**:
A Launch whose target time and launch window have passed with no liftoff reported and no scrub inferred. It is not Scrubbed: nothing says the try was called off.

**Event**:
A watchable space occurrence other than a liftoff, such as a spacewalk, docking, or landing.

**Booster**:
A stage of the rocket that a Launch flies, with a serial number and a flight history: which flight of its own this Launch is, and how long since its last. A Falcon 9 has one; a Falcon Heavy has three. As Launch Library 2 lists them.

**Landing**:
Where and how a Booster is planned to come back, and what happened once it has. Its outcome is not known until it happens, and a Booster with no Landing is expendable or has none planned.

**Pad**:
The specific site a rocket lifts off from, with a known position. Launches point to their Pad, and its position is what Visibility measures from Home.
_Avoid_: Launch site

**Provenance**:
The recorded origin of a piece of information shown in the app: which source asserted it, how it came to be attached to a Launch or Event, and when.

**Asserted**:
A Provenance class for information a source states outright, such as a field returned by the Space Devs.

**Derived**:
A Provenance class for information the app concluded by running a rule, such as a Stream matched by channel, time window, and mission name, or a scrub inferred from a moved target time. Always labeled as matched or inferred by us.

**Unverified**:
A Provenance class for a match backed by neither an assertion nor a rule. Never shown by default.

**Follow**:
A user's opt-in to alerts for a Launch or Event, made by them or made automatically for a Launch whose Visibility is Likely or Possible. Kept only on the device, never sent to our server. A Launch the user unfollows is remembered as decided, so it is not auto-followed again; auto-follow never unfollows anything. A Launch that is Date TBD or Time TBD, or whose try is over, is never auto-followed. A scrubbed Launch's next try is a new Launch, and a Follow carries over to it once (#102): the next try is followed as the scrubbed one was, unless the user had unfollowed the scrubbed one or already decided about the next.

**Target time**:
The currently planned moment of a Launch or Event. It can move before a try, and it carries a precision as stated by its source, from a second up to a year.

**Date TBD**:
A Launch or Event whose target time is not yet known to the day. Listed separately, with no countdown and no alerts.

**Time TBD**:
A Launch or Event whose day is known but whose hour is not. Has no countdown and no alerts.

**Stream**:
A watchable live or replay video feed attached to a Launch or Event.
_Avoid_: Webcast, broadcast, vid_url

**Watch**:
To view a Launch or Event through a Stream.
_Avoid_: See (ambiguous with Visible)

**Reference**:
A link to a page about a Launch or Event, or about what it involves (its rocket, agency, pad or program), such as an official page, a Wikipedia article, or a pad map, shown with its Provenance. Not a Stream, and not an image.
_Avoid_: Link, URL, source

**Home**:
The place the user has set as their own location, used to judge whether a Launch can be seen from where they are.

**Visibility**:
The app's estimate (Likely, Possible, or Unlikely) that a Launch can be seen with the naked eye from Home, based on pad distance, sun position, and sky cover. An estimate, never a promise.
_Avoid_: See, viewable

**Sighting**:
The user's answer to "Did you see it?" about a Launch they followed that has lifted off (In flight, or flown) and was Likely or Possible to be seen: Saw it, Didn't, or Skip. Asked once per Launch, five minutes after its Target time, on the list and on the Launch page. Didn't asks one more thing, why: Clouds, Too far or too low, or Wasn't looking. Kept only on the device, never sent to our server, together with what the estimate had when it was answered: the distance to the pad, the sun's elevation, the forecast sky cover (only if the user opted in to weather where they are), and how far the distances had been tuned. Each Saw it, and each Didn't that says too far or too low, tunes the two distances of Visibility by a small step, within 30% of where they started; Skip, Clouds and Wasn't looking change nothing. The Visibility explanation says when the distances were tuned and by how much, and the user can reset them.

**Supporter**:
An individual who has bought the one-time "Remove ads (supports development)" purchase and so sees no ads. Everyone else who uses the app is on the free, ad-supported path.
_Avoid_: Premium user, paid user, subscriber (it is a single purchase, not a subscription)

**Partner**:
A tourism agency or similar body near a launch site that licenses a version of the app made for its visitors, with its own branding and local content. Not built yet. Whether that version is a separate app or a region mode of this one is undecided.
_Avoid_: Client, customer, tenant
