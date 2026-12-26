import * as Sentry from "@sentry/cloudflare";
import { D1Meter, meterD1 } from "./d1-meter";
import { eventById, listedEvents } from "./api/events";
import { launchById, upcomingLaunches } from "./api/launches";
import { cachedJson } from "./api/read-cache";
import { runTick } from "./ll2/poller";
import { ACTIVITY, errorClass, metricsFor } from "./metrics";
import { parseEventRecentHours, parseRecentHorizonHours, parseSettings, parseStreamRanking } from "./ll2/settings";
import { pushPublisher } from "./push/settings";
import { imagerySettings, refreshImagery } from "./imagery/refresh";
import { refreshWeather, weatherSettings } from "./weather/refresh";
import { refreshYoutube } from "./youtube/refresh";
import { youtubeSettings } from "./youtube/settings";
import { flushReports, reportError, sentryOptions } from "./telemetry";

// Entry point. The logging and abuse policy is in docs/security.md: one log line per request
// with method, matched route, status and (on failure) the error's class only. Never the IP,
// user agent, query string, raw path, body or error message, any of which can carry
// personal data.

type Route = "/health" | "/launches" | "/launches/:id" | "/events" | "/events/:id" | "unmatched";

/** The route a path matches, and its id if it has one. Only the route, never the path, is logged. */
function matchRoute(pathname: string): { route: Route; id?: number } {
  if (pathname === "/health" || pathname === "/launches" || pathname === "/events") return { route: pathname };
  // Our own Launch id (ADR-0003), a positive integer in canonical form; anything else is unmatched.
  const launch = pathname.match(/^\/launches\/([1-9][0-9]{0,14})$/);
  if (launch) return { route: "/launches/:id", id: Number(launch[1]) };
  // An Event's own id (ADR-0011), in the same canonical form.
  const event = pathname.match(/^\/events\/([1-9][0-9]{0,14})$/);
  if (event) return { route: "/events/:id", id: Number(event[1]) };
  return { route: "unmatched" };
}

/** What a stored body depends on besides the data: the deploy, and the settings that shape the Streams. */
const readConfig = (env: Cloudflare.Env, ranking: unknown) =>
  JSON.stringify([
    env.VERSION || "dev",
    ranking,
    youtubeSettings(env as unknown as Record<string, unknown>).inList,
    parseRecentHorizonHours(env as unknown as Record<string, unknown>),
    parseEventRecentHours(env as unknown as Record<string, unknown>),
  ]);

const METHODS = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"];

async function handle(request: Request, env: Cloudflare.Env, { route, id }: ReturnType<typeof matchRoute>): Promise<Response> {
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

  const ranking = () => parseStreamRanking(env as unknown as Record<string, unknown>);
  switch (route) {
    case "/health":
      // VERSION is the git commit SHA injected at deploy time; `dev` locally.
      return Response.json({ version: env.VERSION || "dev" });
    case "/launches":
      return cachedJson(request, env.DB, {
        route,
        config: readConfig(env, ranking()),
        // The cutoff is the clock at build time; the poller bumps the read version when a recent Launch ages out (#47).
        build: async () => {
          const horizon = parseRecentHorizonHours(env as unknown as Record<string, unknown>) * 3_600_000;
          return JSON.stringify(
            await upcomingLaunches(env.DB, ranking(), new Date(Date.now() - horizon).toISOString(), youtubeSettings(env as unknown as Record<string, unknown>).inList),
          );
        },
        wrap: (dataAsOf, launches) => `{"dataAsOf":${JSON.stringify(dataAsOf)},"launches":${launches}}`,
      });
    case "/events":
      return cachedJson(request, env.DB, {
        route,
        config: readConfig(env, ranking()),
        // The cutoff is the clock at build time; the poller makes the copy out of date when an Event ages out.
        build: async () =>
          JSON.stringify(await listedEvents(env.DB, ranking(), Date.now(), parseEventRecentHours(env as unknown as Record<string, unknown>))),
        wrap: (dataAsOf, events) => `{"dataAsOf":${JSON.stringify(dataAsOf)},"events":${events}}`,
      });
    case "/events/:id":
      return cachedJson(request, env.DB, {
        route: `/events/${id}`,
        config: readConfig(env, ranking()),
        build: async () => {
          const event = await eventById(env.DB, id!, ranking());
          return event ? JSON.stringify(event) : null;
        },
        wrap: (dataAsOf, event) => `{"dataAsOf":${JSON.stringify(dataAsOf)},"event":${event}}`,
      });
    case "/launches/:id":
      return cachedJson(request, env.DB, {
        route: `/launches/${id}`,
        config: readConfig(env, ranking()),
        build: async () => {
          const launch = await launchById(env.DB, id!, ranking());
          return launch ? JSON.stringify(launch) : null;
        },
        wrap: (dataAsOf, launch) => `{"dataAsOf":${JSON.stringify(dataAsOf)},"launch":${launch}}`,
      });
  }
}

/** A new handler each call: withSentry instruments the methods it is given, so each wrapper needs its own. */
export const createHandler = () => ({
  async fetch(request: Request, env: Cloudflare.Env): Promise<Response> {
    const matched = matchRoute(new URL(request.url).pathname);
    const { route } = matched;
    const method = METHODS.includes(request.method) ? request.method : "OTHER";

    // D1 usage per request, as numbers only, so the limits we hit can be traced to a route.
    const meter = new D1Meter();
    try {
      const response = await handle(request, { ...env, DB: meterD1(env.DB, meter) }, matched);
      const d1 = meter.snapshot();
      console.log(JSON.stringify({ method, route, status: response.status, ...(d1.queries > 0 ? { d1 } : {}) }));
      return response;
    } catch (err) {
      const error = err instanceof Error ? err.name : "unknown";
      console.error(JSON.stringify({ method, route, status: 500, error }));
      // Counted by route pattern and class only (src/metrics.ts), like the log line above.
      metricsFor(env).record({ activity: ACTIVITY.error, used: route, outcome: errorClass(err) });
      // To the owner's GlitchTip, if SENTRY_DSN is set, scrubbed to the class and stack (src/telemetry.ts).
      reportError(err);
      return new Response("Internal error", { status: 500 });
    }
  },

  // Runs every minute (see `triggers` in wrangler.jsonc). Each tick decides from the clock, the
  // call budget and stored state whether anything is due, so most ticks make no LL2 call.
  async scheduled(_controller: ScheduledController, env: Cloudflare.Env, ctx: ExecutionContext): Promise<void> {
    // Throws (and so logs) if settings are invalid, for example a missing CONTACT_URL or an lldev
    // base URL; nothing is polled until they are fixed.
    const metrics = metricsFor(env);
    let settings: ReturnType<typeof parseSettings>;
    try {
      settings = parseSettings(env as unknown as Record<string, unknown>);
    } catch (err) {
      metrics.record({ activity: ACTIVITY.error, used: "scheduled", outcome: errorClass(err) });
      throw err;
    }
    const send: typeof fetch = (input, init) => fetch(input, init);
    // Push (issue #17) is off without the FCM_SERVICE_ACCOUNT secret, and a bad one never stops polling.
    const publish = pushPublisher(env as unknown as Record<string, unknown>, send, () => Date.now());
    // Forecast sky cover at the pads of upcoming Launches (#16). Its own step: a failure here never stops polling.
    ctx.waitUntil(
      refreshWeather({ db: env.DB, settings: weatherSettings(env as unknown as Record<string, unknown>), fetch: send, now: () => Date.now() }).catch((err) => {
        metrics.record({ activity: ACTIVITY.error, used: "weather", outcome: errorClass(err) });
        reportError(err);
      }),
    );
    // Pictures from NASA's library for the Launches and Events it may have them for (#31). Its own step as well.
    ctx.waitUntil(
      refreshImagery({ db: env.DB, settings: imagerySettings(env as unknown as Record<string, unknown>), fetch: send, now: () => Date.now() }).catch((err) => {
        metrics.record({ activity: ACTIVITY.error, used: "nasa-images", outcome: errorClass(err) });
        reportError(err);
      }),
    );
    // Third-party YouTube broadcasts matched to Launches (#9). Its own step, and a no-op without the YOUTUBE_API_KEY secret.
    ctx.waitUntil(
      refreshYoutube({ db: env.DB, settings: youtubeSettings(env as unknown as Record<string, unknown>), fetch: send, now: () => Date.now() }).catch((err) => {
        metrics.record({ activity: ACTIVITY.error, used: "youtube", outcome: errorClass(err) });
        reportError(err);
      }),
    );
    ctx.waitUntil(
      runTick({ db: env.DB, settings, fetch: send, now: () => Date.now(), publish, metrics }).catch(async (err) => {
        metrics.record({ activity: ACTIVITY.error, used: "scheduled", outcome: errorClass(err) });
        // The tick outlives this handler, so what is reported here is sent before the failure is passed on.
        reportError(err);
        await flushReports();
        throw err;
      }),
    );
  },
}) satisfies ExportedHandler<Cloudflare.Env>;

// Errors go to GlitchTip when the SENTRY_DSN secret is set (docs/error-reporting.md); otherwise this is the handler itself.
export default Sentry.withSentry((env: Cloudflare.Env) => sentryOptions(env), createHandler());
