# NASA library pictures are matched by a rule and stored as metadata, with the match's Provenance inline

#31 shows pictures from NASA's image and video library on the Launch page and the Event page, each credited to NASA. NASA's usage rules say its material
is generally not copyrighted in the United States, on conditions: credit NASA, imply no endorsement, and note that an image credited to others may be
copyrighted. The library says what each item is only by a few fields (`keywords`, `date_created`, `photographer`, `media_type`), so which items belong to
which Launch or Event is a matter of a rule, and the rule's result is a conclusion of ours, not NASA's.

**Decision.** A picture is attached by one deterministic rule (`src/imagery/match.ts`, version 1) and never fuzzily: a keyword of the item equals a name of the
Launch or Event after normalising both (lower case, no spaces, hyphens or punctuation), the item's date is from 60 days before to 14 days after the time, the
photographer's credit starts with `NASA`, and it is an image. Any other item is not attached, and an item with no credit is left out because it cannot be
credited. The result is Derived (ADR-0003): the API says so, names the rule and its version, and lists the inputs that matched (keyword, the name and which form
of it, the window and its anchor, the credit), which the app shows in "Why am I seeing this?".

**Storage.** Metadata only, never the files and never proxied: the library's id, title, date, credit, the addresses of a thumbnail and of the largest size up to
2048 wide, their size, and the library's page. Tables `nasa_image` (one row per library item) and `image_match` (one row for each Launch or Event it is attached to,
with the rule's inputs), purely additive in migration 0012. The match carries its Provenance inline, as ADR-0011 does for Events, because an Event cannot be the
subject of an `attachment` or a `prov_entity` without the rebuild migration that decision avoids; a Launch's pictures use the same two tables so the two pages share
one rule and one shape. A Launch's pictures belong to its own try (each try is its own Launch, ADR-0004).

**Fetching.** A Launch or Event is searched when its time comes within 14 days, again 24 hours before, and daily for 7 days after, at most 100 library requests a day,
with a growing backoff after a failure. A failure, or a search that finds the same items, writes nothing the read API reads. What an up-to-date search no longer finds
is removed, so a Launch whose Target time moves does not keep pictures from the old window.

## Consequences

- The app sees pictures on `GET /launches/:id` and `GET /events/:id` only (an `images` array); the lists do not carry them.
- Pictures exist only for NASA's missions, so most Launches and Events have none and the app shows no section for them.
- Because a match is ours, the app says so and does not suggest NASA vouches for it, and shows "NASA does not endorse Rocket Junkie" on the section.
- The phone requests images from NASA's storage, so NASA sees its address. That is listed for the privacy policy (#26).
- A new table the read API reads has the version triggers of migration 0007; migration 0012 adds them.
- Widening the match (curated missions, other credits) means a new rule version.
