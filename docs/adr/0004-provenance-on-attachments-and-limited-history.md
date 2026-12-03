# Provenance on attachments and inferred facts; limited history; Launches frozen after a scrub

This refines ADR-0003. Provenance attaches not only to items (Launch, Pad, Stream, Reference) but also to *attachments* (a Stream or Reference attached to a Launch, a Launch's link to its previous try) and to *inferred facts* (for example, "this Launch is Scrubbed"). Without that, the "Why am I seeing this?" sheet could not explain a Derived Stream match or an inferred scrub, which are the cases it exists for. Plain fields a source states, such as a name, inherit the assertion of the item they belong to rather than carrying their own.

Attachments name their subject (a type and an id), so Events can later have Streams and References without reshaping the Stream records. The database cannot enforce a foreign key on that pair, so the domain module is the only writer and checks that the subject exists.

Only target time and status keep earlier values, recorded when the value changes, because scrub inference needs to know that a target time moved after it passed. Every other field holds its latest value with its Provenance. We store no raw Launch Library 2 payloads, and a field missing from an LL2 response (a lighter detail level may omit it) never retracts a stored value.

A Provenance class never changes on an existing record. A stronger match, such as a rule later matching a Stream first recorded as Unverified, is a new record next to the old one; default reads exclude Unverified by class alone.

LL2 keeps one mutable record per launch while we keep one Launch per try. After a scrub, the scrubbed Launch is frozen (its target time and status never change again) and LL2 updates apply only to the latest try. Several Launches can therefore share one LL2 identifier, and the latest of them is the live one.

## Considered Options

- **Provenance on every individual field.** Rejected: heavy bookkeeping for fields no one asks "why" about.
- **Append-only history of everything LL2 says.** Rejected: LL2 offers several levels of detail, many fields do not apply to a given launch, and storing every assertion turns polling into churn and noise. Keeping history for target time and status covers what scrub inference needs.
- **Streams and References attached directly to a Launch.** Rejected: adding Events would need a migration of existing attachments. Typed attachments cost one extra column, and the attachment record is needed anyway to hold how a match was made.

## Consequences

- History we choose not to keep cannot be recovered later. If another field turns out to need history, it starts accumulating from the day we add it.
- The source's identifier is not unique per Launch, so "find the live Launch for this LL2 record" is an explicit lookup.
- Integrity of attachments depends on every write going through the domain module.
