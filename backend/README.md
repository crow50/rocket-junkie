# Rocket Junkie backend

A Cloudflare Worker with a D1 database, per
[ADR-0002](../docs/adr/0002-single-poller-backend-phone-side-alerts.md). It is the only
component that talks to Launch Library 2. Terms follow [`CONTEXT.md`](../CONTEXT.md).

Right now it exposes one endpoint:

| Route         | Response                                              |
| ------------- | ----------------------------------------------------- |
| `GET /health` | `200` with `{"version": "<git sha>"}`, or `dev` locally |

Every route is https only, rate limited per client (60 requests a minute), refuses
unexpected methods and query parameters, sends no CORS headers and logs no personal data.
See the [security baseline](../docs/security.md) for the threat checklist and the logging
and abuse policy.

## Develop and test (no Cloudflare account needed)

Requires Node 22.23.5 (see `.nvmrc`).

```bash
cd backend
npm ci
npm run typecheck
npm test
```

Tests run inside the Workers runtime against a local in-memory D1. Before each test file,
every file in `migrations/` is applied with Cloudflare's own migration mechanism.

```bash
npx wrangler d1 migrations apply DB --local   # apply migrations to the local dev database
npm run dev                                    # run the Worker locally at https://localhost:8787
```

Add a migration with `npx wrangler d1 migrations create DB <name>`. If you change
`wrangler.jsonc`, run `npm run cf-typegen` and commit the updated `worker-configuration.d.ts`.

## One-time human setup

These steps need the owner's Cloudflare account. They are tracked in
[#25 Create accounts and wire up secrets](https://github.com/crow50/rocket-junkie/issues/25).
Nothing in this repository contains an account ID, token or real database ID.

1. Create a [Cloudflare account](https://dash.cloudflare.com/sign-up).
2. Log in from your machine: `npx wrangler login`.
3. Create the database: `npx wrangler d1 create rocket-junkie`.
4. Copy the `database_id` it prints into `wrangler.jsonc`, replacing the
   `00000000-0000-0000-0000-000000000000` placeholder. Local dev and tests ignore this value.
5. Apply migrations to the real database: `npx wrangler d1 migrations apply DB --remote`.
6. Deploy, supplying the version (the git commit SHA) at deploy time:

   ```bash
   npx wrangler deploy --var VERSION:$(git rev-parse HEAD)
   ```

   Without `--var VERSION:...`, `/health` reports `dev`.
7. Check it: `curl https://<your-worker>.workers.dev/health`.
8. In the dashboard, confirm Workers Logs has invocation logs off and no Logpush job exists
   (see the [security baseline](../docs/security.md)).

CI only runs tests. It does not deploy and needs no secrets.

## Pinned versions

Node, wrangler, Vitest, the Workers Vitest plugin and TypeScript are pinned to exact versions
in `package.json` and `.nvmrc`. The Workers compatibility date is pinned in `wrangler.jsonc`.

## Data model

Migration `0002_provenance_data_model.sql` and `src/domain.ts` implement
[ADR-0003](../docs/adr/0003-provenance-first-data-model.md) as refined by
[ADR-0004](../docs/adr/0004-provenance-on-attachments-and-limited-history.md). Only the domain
module writes; it checks attachment subjects and derivation sources, which the database cannot.

| Table | PROV concept |
| --- | --- |
| `prov_entity` | **Entity**: every stored thing that can be explained (a Launch, Pad, Stream, Reference, attachment, a Launch's previous-Launch link, an inferred fact), with its class `Asserted` / `Derived` / `Unverified` |
| `prov_activity` | **Activity**: one retrieval or rule run (`method`, `retrieved_at`, `source_url`) |
| `prov_agent` | **Agent**: the source that asserted, or the rule and its version that derived |
| `prov_derivation` | **wasDerivedFrom**: a Derived entity to the entities it came from |
| `launch`, `pad`, `stream`, `reference` | item rows, each pointing at its entity |
| `attachment` | a Stream or Reference attached to a subject (`subject_type`, `subject_id`; `launch` only in v1) |
| `launch_previous` | a Launch's link to its previous try, with its own entity |
| `fact` | an inferred fact such as status `Scrubbed`; always Derived |
| `launch_history` | earlier target time and status values only |

Classes never change: a stronger match is a new record. Default reads exclude Unverified by class
alone (`includeUnverified` opts in). A Scrubbed Launch's target time and status are frozen.
