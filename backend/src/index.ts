import { runTick } from "./ll2/poller";
import { parseSettings } from "./ll2/settings";

// Entry point. The logging and abuse policy is in docs/security.md: one log line per request
// with method, matched route, status and (on failure) the error's class only. Never the IP,
// user agent, query string, raw path, body or error message, any of which can carry
// personal data.

const ROUTES = ["/health"] as const;
type Route = (typeof ROUTES)[number] | "unmatched";

const METHODS = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"];

async function handle(request: Request, env: Cloudflare.Env, route: Route): Promise<Response> {
  // TLS only. Refuse rather than redirect: a redirect would still answer over plain http.
  if (new URL(request.url).protocol !== "https:") {
    return new Response("HTTPS required", { status: 403 });
  }

  // Per-client rate limit. The IP is the counter's key only: never stored or logged.
  const client = request.headers.get("CF-Connecting-IP") ?? "unknown";
  const { success } = await env.CLIENT_LIMITER.limit({ key: client });
  if (!success) {
    return new Response("Too many requests", { status: 429, headers: { "Retry-After": "60" } });
  }

  if (route === "unmatched") {
    return new Response("Not found", { status: 404 });
  }

  // Input validation: each route states the methods and query parameters it accepts
  // (none, so far) and anything else is refused before it reaches a handler.
  if (request.method !== "GET") {
    return new Response("Method not allowed", { status: 405, headers: { Allow: "GET" } });
  }
  if (new URL(request.url).search !== "") {
    return new Response("Unexpected query parameters", { status: 400 });
  }

  // VERSION is the git commit SHA injected at deploy time; `dev` locally.
  return Response.json({ version: env.VERSION || "dev" });
}

export default {
  async fetch(request: Request, env: Cloudflare.Env): Promise<Response> {
    const { pathname } = new URL(request.url);
    const route: Route = ROUTES.find((r) => r === pathname) ?? "unmatched";
    const method = METHODS.includes(request.method) ? request.method : "OTHER";

    try {
      const response = await handle(request, env, route);
      console.log(JSON.stringify({ method, route, status: response.status }));
      return response;
    } catch (err) {
      const error = err instanceof Error ? err.name : "unknown";
      console.error(JSON.stringify({ method, route, status: 500, error }));
      return new Response("Internal error", { status: 500 });
    }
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
