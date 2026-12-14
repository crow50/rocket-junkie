# Stream details are fetched at milestones and on events, not by raising the polling level

This refines ADR-0005, which anticipated that a later issue needing more fields would raise the polling level. For streams we chose targeted lookups instead. Launch Library 2 gives the top-level stream list only at the `detailed` level (the mission-level list at `normal` does not match it), detailed payloads are much heavier, and stream links appear late: about 25 hours before one launch, LL2 listed only its X stream. So regular polls stay at `normal`, and a Launch gets a detailed lookup by id at set moments: when its target time is first known to the hour, about 24 hours before liftoff, and about 1 hour before. Two events also trigger a lookup: the Launch's `webcast_live` flag turning true (to learn which stream is live), and it turning false or the Launch reaching an outcome (to end "live", pick up post-launch videos, and withdraw removed streams). The lookup accepts a per-request detail level. Milestones follow the current target time and each fires once per target-time value.

A Stream missing from a detailed response that includes the stream list is withdrawn (kept for history, hidden from the API); a lighter response never withdraws anything. LL2 editors add The Space Devs' post-launch videos after a launch and keep only the best English, hosted streams, so removals after liftoff are expected.

References follow the same route (#10). The Launch's own `info_urls` exist only at the `detailed` level, so they arrive with these lookups and polls stay at `normal`. The same withdrawal rule applies to References.

## Considered Options

- **Incremental polls at `detailed`, plus a detailed sweep of the next 14 days.** Proposed first and rejected by the owner: it creates noise, and the 14-day window churns whenever the timeline changes.
- **Everything at `detailed`.** Rejected: heavy payloads for data that only matters near launch.
- **Use the mission-level stream links available at `normal`.** Rejected: in sampled responses they were empty while the top-level list was not.

## Consequences

- Stream data can lag LL2 by up to the gap between milestones, apart from the event triggers.
- The event triggers depend on `webcast_live` flipping in the regular polls, which run about every 5 minutes near a launch.
- Each lookup costs one call from the budget, and the 24-hour and 1-hour lookups are deadline-driven, so they rank above sweeps.
- A stored per-stream `live` flag is trusted only while the Launch's `webcast_live` is true.
