# Events have their own tables, with their provenance stored inline

Events (#28: spacewalks, dockings, landings, and the other watchable things that are not a liftoff) need somewhere to live and a way to say where each fact came from. ADR-0003 and ADR-0004 give Launches, Pads, Streams and References one provenance model: every stored item points at a `prov_entity`, and a Stream or Reference is attached to its subject through `attachment`. That model could not take an Event without a migration: migration 0002 restricts `prov_entity.kind`, `attachment.subject_type` and `fact.subject_type` with `CHECK` constraints that name only the Launch's kinds, and SQLite cannot change a `CHECK`. Nine tables refer to `prov_entity`. Widening the constraints means rebuilding three of the core tables in a migration that the Worker's deploy command applies to the production database on merge, once, on live data, and a revert of the commit does not undo it.

**Decision (the owner's, 25 December 2026).** Events get their own tables (`event`, `event_launch`, `event_stream`, `event_reference`; migration 0011), purely additive, and carry their provenance in their own columns: always Asserted, by Launch Library 2, with `retrieved_at`, `source_url` and the `method`. A Stream's or Reference's withdrawal is a `withdrawn_at` on its row. The Stream and Reference rules (ADR-0006) are the same: one Stream per URL, a Stream LL2 stops listing in a response that includes the list is withdrawn, and a response without the list withdraws nothing. The normalizers that read `vid_urls` and `info_urls` are shared with Launches.

## Consequences

- Nothing existing is touched: no `CHECK` is changed, no table is rebuilt, and the migration is safe to apply to a database with data.
- The API shows an Event's provenance in the same shape as a Launch's (`class`, `agent`, `method`, `retrievedAt`, `sourceUrl`), so a client does not care how it is stored.
- An Event cannot be the subject of a Derived fact, such as a Scrubbed status, and cannot be named by `prov_derivation`. Events have no such need in #28 or #29. If that changes, the tables are folded into the shared model by the rebuild migration this decision avoids, with the copy step now only a move of rows.
- A new table the read API reads must have the read-version triggers of migration 0007; migration 0011 adds them for the four Event tables.
