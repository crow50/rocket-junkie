# Rocket Junkie backend

A Cloudflare Worker with a D1 database, per
[ADR-0002](../docs/adr/0002-single-poller-backend-phone-side-alerts.md). It is the only
component that talks to Launch Library 2. Terms follow [`CONTEXT.md`](../CONTEXT.md).

Right now it exposes one endpoint:

| Route         | Response                                              |
| ------------- | ----------------------------------------------------- |
| `GET /health` | `200` with `{"version": "<git sha>"}`, or `dev` locally |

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
npm run dev                                    # run the Worker locally at http://localhost:8787
```

Add a migration with `npx wrangler d1 migrations create DB <name>`. If you change
`wrangler.jsonc`, run `npm run cf-typegen` and commit the updated `worker-configuration.d.ts`.

`.npmrc` sets `legacy-peer-deps=true` because npm 10 crashes resolving this dependency tree
without it.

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

CI only runs tests. It does not deploy and needs no secrets.

## Pinned versions

Node, wrangler, Vitest, the Workers Vitest plugin and TypeScript are pinned to exact versions
in `package.json` and `.nvmrc`. The Workers compatibility date is pinned in `wrangler.jsonc`.
