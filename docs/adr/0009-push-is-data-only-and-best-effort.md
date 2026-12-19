# Push is data-only, to a topic condition, and best effort

This refines [ADR-0002](0002-single-poller-backend-phone-side-alerts.md). The backend tells phones about
changes through FCM topics; the phone does all the targeting. Details are in [docs/push.md](../push.md).

- **Data messages only.** A `notification` message would be shown by the system without our code, so the app
  could not apply Follows, skip a Date TBD Launch or avoid repeating itself. Every message is a data
  message that the app turns into an alert or into nothing.
- **One message to a condition.** A Launch's change goes to `'all' in topics || 'pad-…' in topics ||
  'agency-…' in topics`, so a phone subscribed to several topics still gets one message.
- **Current values, not a diff.** The message holds the Launch's values now. The phone already remembers
  what it last saw, so it tells a change from a repeat, which also makes a replay or a late message harmless.
- **Detected where the data is already in hand.** The Launch normalizer holds the stored and the incoming
  values, so a change costs no D1 query (ADR-0007). The poller publishes after its writes, so a message is
  never sent about data that was not stored.
- **Best effort, no outbox.** A failed send is counted and dropped. The phone reconciles with the list the
  next time it reads it.

## Considered Options

- **An outbox table drained by each tick.** At-least-once delivery, but a write per change and reads to
  drain it, on a database we already overspend (ADR-0007). Revisit if missed alerts show up in practice.
- **One message per topic.** Simpler, but a phone subscribed to `all` and to its Pad would get each change
  twice.
- **Per-device tokens.** Needs a stored token per user, which ADR-0002 rules out.

## Consequences

- A phone that is offline for more than an hour (`ttl`) misses the message and relies on the list.
- Changing the message needs the phone to be able to read both versions; the fixture shared by the two
  test suites is how that is checked.
- The first deploy with the secret set can send for changes that happen in the first poll after it.
