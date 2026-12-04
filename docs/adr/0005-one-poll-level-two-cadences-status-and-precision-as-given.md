# One poll detail level in two cadences; status and precision stored as Launch Library 2 gives them

This refines ADR-0002 and ADR-0004. Launch Library 2 (LL2) serves three levels of detail (`list`, `normal`, `detailed`), and many fields do not apply to a given launch. We poll at one level, `normal`, named explicitly as a setting so an upstream change of default cannot alter our payloads. That level has everything the Launch and Pad records need. A later issue that needs more fields raises the setting.

Polling has two cadences, both one call. Frequent incremental polls fetch only launches changed since the last poll, restricted to a window ahead (about 90 days). A slower sweep fetches the whole window, and catches launches that entered the window as time passed or went absent. A launch absent from a sweep gets one lookup by id, which tells us whether it flew, was delayed beyond the window, or was removed. Launches with Quarter, Half or Year precision are never kept, because LL2 gives them placeholder dates that can fall inside the window. The call budget is a setting (default 15 an hour, the anonymous limit), not something inferred from headers.

LL2's status and target-time precision are stored exactly as given, and never collapsed into our own smaller sets. LL2's full status list was not retrievable, so unseen statuses will occur and must pass through; mapping to app categories happens when data is read, where it can be fixed without re-ingesting. Collapsing precision would make a "sometime in 2026" launch read as a specific month.

## Considered Options

- **Sweep in `list` mode, then fetch a detailed record for each new launch.** Rejected: more calls, two payload shapes to handle, and a newly seen launch would lack its pad, rocket and agency until the second call.
- **`detailed` everywhere.** Rejected for now: heavier payloads for fields no current normalizer uses (the top-level stream and info links belong to later issues). Revisit when Streams and References are ingested.
- **A full sweep on every poll.** Rejected: it cannot fit the free call budget when polling every few minutes near a launch.
- **Mapping status and precision into fixed sets on ingest.** Rejected: unseen values would be lost or mislabelled, and correcting the mapping would mean re-ingesting.

## Consequences

- The changed-since filter was only verified at `list` level. It should work at `normal`, but this is unconfirmed until real responses are captured by the owner.
- Sweeps carry a bigger payload than incremental polls, so Worker CPU per run needs measuring.
- A launch moved beyond the window, or made coarser than a month, stops being updated by the incremental poll and is found only through the sweep and its lookup.
- Every reader of status or precision must tolerate values we have not seen.
