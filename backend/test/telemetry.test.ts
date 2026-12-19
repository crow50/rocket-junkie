import * as Sentry from "@sentry/cloudflare";
import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { createHandler } from "../src/index";
import { readDsn, scrubEvent, sentryOptions } from "../src/telemetry";

// Error reporting (docs/error-reporting.md). What matters is what would leave the Worker, so these
// tests replace the transport's fetch and read the envelopes the SDK actually builds.

const DSN = "https://0123456789abcdef0123456789abcdef@glitchtip.example.com/3";

describe("the DSN", () => {
  it("is off when the secret is not set", () => {
    expect(readDsn({})).toBeUndefined();
    expect(readDsn({ SENTRY_DSN: "" })).toBeUndefined();
  });

  it("is used when it is an https DSN", () => {
    expect(readDsn({ SENTRY_DSN: DSN })).toBe(DSN);
  });

  it("is refused when it is plain http, or has no key or project", () => {
    expect(readDsn({ SENTRY_DSN: "http://key@glitchtip.example.com/2" })).toBeUndefined();
    expect(readDsn({ SENTRY_DSN: "https://glitchtip.example.com/3" })).toBeUndefined();
    expect(readDsn({ SENTRY_DSN: "https://key@glitchtip.example.com/" })).toBeUndefined();
    expect(readDsn({ SENTRY_DSN: "not a url" })).toBeUndefined();
  });
});

describe("scrubbing an event", () => {
  it("keeps the class, the stack and the release, and drops everything a request or message carries", () => {
    const event = scrubEvent({
      type: undefined,
      release: "rocket-junkie-backend@abc",
      request: { url: "https://x/launches?lat=1", headers: { "user-agent": "Pixel" }, cookies: { a: "b" } },
      user: { id: "1", ip_address: "198.51.100.77" },
      server_name: "host",
      transaction: "GET /home/51.5,-0.1",
      message: "for 198.51.100.77",
      breadcrumbs: [{ message: "fetch https://x/?lat=1" }],
      extra: { a: 1 },
      tags: { colo: "LHR" },
      contexts: { runtime: { name: "cloudflare" }, cloud_resource: { "cloud.region": "LHR" }, culture: { timezone: "Europe/London" } },
      exception: {
        values: [
          {
            type: "TypeError",
            value: "no row for 198.51.100.77",
            mechanism: { type: "generic", handled: false, data: { url: "https://x/?lat=1" } },
            stacktrace: { frames: [{ filename: "index.js", function: "handle", lineno: 3, vars: { lat: 1 }, context_line: "x" }] },
          },
        ],
      },
    });
    const sent = JSON.stringify(event);
    for (const value of ["198.51.100.77", "Pixel", "LHR", "Europe/London", "51.5", "lat=1"]) expect(sent).not.toContain(value);
    expect(event.release).toBe("rocket-junkie-backend@abc");
    expect(event.contexts).toEqual({ runtime: { name: "cloudflare" } });
    const [exception] = event.exception!.values!;
    expect(exception.type).toBe("TypeError");
    expect(exception.stacktrace!.frames![0]).toMatchObject({ filename: "index.js", function: "handle", lineno: 3 });
  });
});

describe("what leaves the Worker", () => {
  const ip = "198.51.100.77";
  const userAgent = "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP4A.250105.002)";
  const lat = "51.50735";
  const lon = "-0.12776";
  const personalData = [ip, userAgent, "Pixel 9", lat, lon, "LHR", "London", "GB"];

  /** The Worker, wrapped as in production but with a transport that keeps what it is asked to send. */
  function worker(sent: { url: string; body: string }[], extra: Record<string, unknown> = {}) {
    const capture: typeof fetch = async (input, init) => {
      const body = init?.body;
      sent.push({
        url: typeof input === "string" ? input : (input as Request).url,
        body: typeof body === "string" ? body : new TextDecoder().decode(body as Uint8Array),
      });
      return new Response("{}", { status: 200 });
    };
    const wrapped = Sentry.withSentry((e: Cloudflare.Env) => sentryOptions(e, { transportOptions: { fetch: capture }, cacheClient: false }), createHandler());
    const waiting: Promise<unknown>[] = [];
    const ctx = { waitUntil: (p: Promise<unknown>) => waiting.push(p), passThroughOnException() {}, props: {} } as unknown as ExecutionContext;
    const failingEnv = {
      ...env,
      ...extra,
      // The rate limiter is the first thing a request touches, so the failure happens as a request does.
      CLIENT_LIMITER: {
        limit(): never {
          throw new Error(`lookup failed for ${ip} at ${lat},${lon} (${userAgent})`);
        },
      },
    } as unknown as Cloudflare.Env;
    return {
      async get() {
        const request = new Request(`https://example.com/health?lat=${lat}&lon=${lon}`, {
          headers: { "CF-Connecting-IP": ip, "User-Agent": userAgent, Cookie: "session=secret" },

        });
        const res = await (wrapped.fetch as (r: Request, e: Cloudflare.Env, c: ExecutionContext) => Promise<Response>)(request, failingEnv, ctx);
        // The SDK sends once the response body is read, as the runtime does.
        const body = await res.text();
        await Promise.allSettled(waiting);
        return { status: res.status, body };
      },
    };
  }

  it("sends nothing without a DSN", async () => {
    const sent: { url: string; body: string }[] = [];
    const res = await worker(sent).get();
    expect(res.status).toBe(500);
    expect(sent).toEqual([]);
  });

  it("reports a failure to the DSN's project, by class and stack, without anything about the request", async () => {
    const sent: { url: string; body: string }[] = [];
    const res = await worker(sent, { SENTRY_DSN: DSN }).get();
    expect(res.status).toBe(500);
    // The Worker's answer is unchanged, and an event went to the project the DSN names.
    expect(sent.length).toBeGreaterThan(0);
    for (const { url, body } of sent) {
      expect(url).toContain("https://glitchtip.example.com/api/3/envelope/");
      for (const value of personalData) expect(body).not.toContain(value);
      expect(body).not.toContain("session=secret");
      expect(body).not.toContain("lookup failed");
    }
    const events = sent.map((s) => s.body).join("\n");
    expect(events).toContain('"type":"Error"');
    expect(events).toContain("rocket-junkie-backend@");
  });
});

describe("the options", () => {
  it("switch off every data category, so a new SDK default cannot widen what is collected", () => {
    const options = sentryOptions({ VERSION: "abc" } as Cloudflare.Env);
    expect(options.dataCollection).toMatchObject({
      userInfo: false,
      cookies: false,
      httpHeaders: { request: false, response: false },
      httpBodies: [],
      urlQueryParams: false,
      stackFrameVariables: false,
    });
    expect(options.tracesSampleRate).toBe(0);
    expect(options.release).toBe("rocket-junkie-backend@abc");
  });
});
