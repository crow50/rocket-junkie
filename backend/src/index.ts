import { runTick } from "./ll2/poller";
import { parseSettings } from "./ll2/settings";

export default {
  async fetch(request: Request, env: Cloudflare.Env): Promise<Response> {
    const { pathname } = new URL(request.url);

    if (request.method === "GET" && pathname === "/health") {
      // VERSION is the git commit SHA injected at deploy time; `dev` locally.
      return Response.json({ version: env.VERSION || "dev" });
    }

    return new Response("Not found", { status: 404 });
  },

  // Runs every minute (see `triggers` in wrangler.jsonc). Each tick decides from the clock, the
  // call budget and stored state whether anything is due, so most ticks make no LL2 call.
  async scheduled(_controller: ScheduledController, env: Cloudflare.Env, ctx: ExecutionContext): Promise<void> {
    // Throws (and so logs) if settings are invalid, for example a missing CONTACT_URL or an lldev
    // base URL; nothing is polled until they are fixed.
    const settings = parseSettings(env as unknown as Record<string, unknown>);
    ctx.waitUntil(runTick({ db: env.DB, settings, fetch: (input, init) => fetch(input, init), now: () => Date.now() }));
  },
} satisfies ExportedHandler<Cloudflare.Env>;
