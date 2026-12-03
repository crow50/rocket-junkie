# Provenance-first data model; each try is its own Launch

Every Stream, reference link, image, and inferred fact shown in the app carries Provenance: which source asserted it, how it was attached to a Launch or Event, and when. It is stored as PROV-shaped relational records (Entity, Activity, Agent) classed as Asserted, Derived, or Unverified, and surfaced to the user as a "Why am I seeing this?" sheet. This directly targets the owner's core pain of cross-checking that a page or stream really belongs to this Launch.

Launch Library 2 keeps one mutable record per launch with free-text update notes and no structured scrub or attempt data. We deliberately do not mirror that. Each try is its own Launch; a scrubbed try is marked Scrubbed and the next try refers back to it. Scrubs are inferred where LL2 does not say so (target time passed without liftoff, then moved later) and labeled Derived.

## Considered Options

- **Literal W3C PROV-O (RDF or JSON-LD, triple store).** Rejected: the stack cost buys nothing the product needs. The relational shape stays exportable to PROV-JSON later, which keeps the door open to the future public mirror.
- **One Launch with a list of Attempts.** Rejected by the owner ("a launch is a launch"). It would also hide scrubbed tries inside another record rather than making them referenceable.
- **Show only what a source asserts.** Rejected: it would drop useful matches such as third-party Streams. Derived matches are shown, always labeled, and never fuzzy; Unverified matches are hidden by default.

## Consequences

- Our Launch IDs differ from Launch Library 2's, so syncing must reconcile LL2 records with derived tries.
- Scrub inference can be wrong. The Provenance sheet must make clear what was inferred and from what.
- Redistributing data later as a mirror is possible, and Provenance is the added value that makes it more than a copy.
