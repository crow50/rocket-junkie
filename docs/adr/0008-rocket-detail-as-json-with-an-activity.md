# A Launch's rocket detail is stored as JSON with the retrieval it came from

This follows ADR-0003, ADR-0004 and ADR-0006. The Launch page shows the rocket's configuration, each booster's reuse history and each booster's landing (issue #60). Launch Library 2 gives the configuration's spec sheet and the `launcher_stage` list (boosters, with `landing`) only at its `detailed` level; at `normal` the rocket is just its name, variant and family. So this data arrives with the detailed lookups ADR-0006 already makes, at the same milestones and events (including the lookup after an outcome, which is when a landing's result appears), and costs no LL2 call of its own.

Two parts are kept per Launch, each as one JSON text: the **vehicle** (the configuration) and the **boosters** (an array of stages, each with its landing). They are written together, at most once per lookup, and only when either changed, so an unchanged lookup writes nothing (and, by ADR-0007, leaves the read API's version alone). Their Provenance is the retrieval that last wrote them, through `activity_id`, as `launch_history` does. The source is always Launch Library 2, so the class is always Asserted; nothing about a rocket is derived.

A part a response does not give is kept as it was, as ADR-0004 says for any field: a lighter response, or a detailed one that has no `launcher_stage` at all or a configuration it cannot read, never retracts what a fuller one said. A stage list that is present and empty is different: it is LL2 saying it lists none (a booster taken off the Launch), as an empty stream list withdraws Streams, so the stored boosters become an empty list. Values are stored as LL2 gives them, in its units (metres, tonnes, kilonewtons, kilograms), with LL2's `turn_around_time` read as whole seconds. A type or landing place not seen before passes through under the name given. A scrubbed try is left as it was.

## Considered Options

- **A `rocket_detail` Provenance entity, with its own table per part.** Rejected for now. It would need a new `prov_entity` kind, and SQLite cannot change that column's CHECK without rebuilding the table every item row points at. A JSON value with an activity is what `launch_history` already does, and there is nothing to query by.
- **Columns for every vehicle and booster field.** Rejected: dozens of columns for values only ever read whole, with a migration for each field LL2 adds.
- **`launch_stage` and `landing` as their own tables, one row per booster.** Rejected for the same reason, and because a Launch has one to three stages. Revisit if something needs to ask "every booster that has flown 20 times" across Launches (booster history is out of scope for #60).
- **Raising the polling level to `detailed`.** Rejected in ADR-0006.

## Consequences

- Until a Launch has had a detailed lookup (the first is made when its target time is known to the hour, then about 24 hours and 1 hour before liftoff) `rocketDetail` is `null`. The page shows nothing for it, not a placeholder.
- A booster's reuse and a landing's place can be assigned late, or change, up to liftoff; the 24-hour and 1-hour lookups pick the change up, and an unplanned change in between is seen only at the next lookup.
- The table is read by the API, so it has the read-version triggers of ADR-0007. A table added to the read API later must get them too.
- Querying across Launches (all drone-ship landings, say) needs SQLite's JSON functions or a later migration into columns.
- Both parts share one retrieval (`activity_id`), so the Provenance says when the stored value was last written, not when LL2 last confirmed it, and when one part changed and the other was kept it names the later retrieval for both. A lookup that finds nothing changed writes nothing, so the stored retrieval stays the one that first showed this value.
- The configuration's launch and landing counts (`totalLaunches`, `successfulLandings`, and so on) are LL2's counts as of the lookup, so a Launch that flew long ago shows the count from when it was last looked up, not from its liftoff.
- A landing with no outcome after liftoff is shown as "result not reported", from the Launch's own status, so a missing outcome is not mistaken for a landing still to come.
