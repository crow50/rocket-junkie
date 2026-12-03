# One polling backend; alert targeting happens on the phone

A single small backend (Cloudflare Workers with D1) is the only thing that talks to Launch Library 2. It polls adaptively, stores normalized data with Provenance, and pushes changes through FCM topics (for example per pad, per agency, or all). There are no accounts. Home and Follows never leave the phone: the phone receives the topic messages, computes Visibility, fetches cloud cover directly from the weather service, and schedules its own local reminders.

We chose this because Launch Library 2 allows only 15 calls per hour per IP on the free tier and asks clients to cache server-side, and because it lets location-based auto-follow work without the server ever storing where the user lives.

## Considered Options

- **Server-side targeting with a coarse Home per push token.** Better timing and no dependence on Android background limits, but the server would store location tied to a device. Rejected for now. Revisit if on-device reliability under Android battery restrictions proves poor.
- **Firebase Cloud Functions with Firestore.** One vendor, but a document store fits the PROV-shaped provenance model and a future public mirror less well than a relational one.
- **A small VPS with Postgres.** A dedicated IP fits the free rate limit and is the most flexible, but the owner would take on patching and backups.

## Consequences

- Cloudflare egress IPs are shared, so the free per-IP limit can be consumed by other tenants. We plan to use a paid Space Devs API key (a recurring cost, and a way to support the data source) to avoid throttling.
- Reliable local notifications under Android Doze and battery restrictions are the main technical risk.
- Standard ad SDKs ship in the app, so the app does not advertise itself as non-tracking. This decision limits what our own server knows; it is not a privacy claim about the app as a whole.
