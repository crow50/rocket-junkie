import { env, exports } from "cloudflare:workers";
import { afterEach, describe, expect, it, vi } from "vitest";

// Backend security baseline (#23). Everything is observed through the Worker's fetch handler.
// Client IPs are from the documentation ranges (RFC 5737); each test uses its own so
// rate-limit counters do not leak between tests.

function get(path: string, ip: string, init: RequestInit = {}) {
  return exports.default.fetch(`https://example.com${path}`, {
    ...init,
    headers: { "CF-Connecting-IP": ip, ...(init.headers as Record<string, string>) },
  });
}

describe("rate limiting", () => {
  // The policy: 60 requests per client per 60 seconds.
  const LIMIT = 60;

  it("answers 429 once a client exceeds its limit", async () => {
    const ip = "192.0.2.10";
    for (let i = 0; i < LIMIT; i++) {
      expect((await get("/health", ip)).status).toBe(200);
    }
    const over = await get("/health", ip);
    expect(over.status).toBe(429);
    expect(over.headers.get("retry-after")).toBe("60");
  });

  it("does not limit one client because another exceeded its limit", async () => {
    for (let i = 0; i <= LIMIT; i++) await get("/health", "192.0.2.20");
    expect((await get("/health", "192.0.2.21")).status).toBe(200);
  });
});

describe("logs", () => {
  // Personal data a request can carry: its IP, its device (user agent) and a location.
  const ip = "198.51.100.77";
  const userAgent = "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP4A.250105.002)";
  const lat = "51.50735";
  const lon = "-0.12776";
  const personalData = [ip, userAgent, "Pixel 9", lat, lon];

  afterEach(() => vi.restoreAllMocks());

  /** Every line written to the console while `run` executes. */
  async function captureLogs(run: () => Promise<unknown>): Promise<string[]> {
    const lines: string[] = [];
    for (const level of ["log", "info", "warn", "error", "debug"] as const) {
      vi.spyOn(console, level).mockImplementation((...args: unknown[]) => {
        lines.push(args.map((a) => (typeof a === "string" ? a : JSON.stringify(a))).join(" "));
      });
    }
    await run();
    return lines;
  }

  const headers = { "CF-Connecting-IP": ip, "User-Agent": userAgent };

  it("records each request without its IP, device or location", async () => {
    const lines = await captureLogs(() =>
      exports.default.fetch(`https://example.com/health?lat=${lat}&lon=${lon}`, { headers }),
    );
    expect(lines.length).toBeGreaterThan(0);
    for (const line of lines) {
      for (const value of personalData) expect(line).not.toContain(value);
    }
  });

  it("records an unknown path without the path itself", async () => {
    const lines = await captureLogs(() =>
      exports.default.fetch(`https://example.com/home/${lat},${lon}`, { headers }),
    );
    expect(lines.length).toBeGreaterThan(0);
    for (const line of lines) {
      for (const value of personalData) expect(line).not.toContain(value);
    }
  });

  it("records a failure without the error's message, which may echo request data", async () => {
    const { default: worker } = await import("../src/index");
    const failingEnv = {
      ...env,
      get VERSION(): string {
        throw new Error(`lookup failed for ${ip} at ${lat},${lon}`);
      },
    };
    let res: Response | undefined;
    const lines = await captureLogs(async () => {
      res = await worker.fetch(new Request("https://example.com/health", { headers }), failingEnv);
    });
    expect(res?.status).toBe(500);
    expect(await res?.text()).not.toContain(ip);
    expect(lines.length).toBeGreaterThan(0);
    for (const line of lines) {
      for (const value of personalData) expect(line).not.toContain(value);
    }
  });
});

describe("TLS only", () => {
  it("refuses a plain-http request instead of answering or redirecting it", async () => {
    const res = await exports.default.fetch("http://example.com/health", {
      headers: { "CF-Connecting-IP": "203.0.113.30" },
    });
    expect(res.status).toBe(403);
    expect(res.headers.get("location")).toBeNull();
  });
});

describe("CORS closed", () => {
  const origin = "https://evil.example";

  it("grants no cross-origin read of a normal response", async () => {
    const res = await get("/health", "203.0.113.40", { headers: { Origin: origin } });
    expect(res.status).toBe(200);
    expect(res.headers.get("access-control-allow-origin")).toBeNull();
  });

  it("refuses a preflight request and grants nothing", async () => {
    const res = await get("/health", "203.0.113.41", {
      method: "OPTIONS",
      headers: { Origin: origin, "Access-Control-Request-Method": "GET" },
    });
    expect(res.ok).toBe(false);
    for (const name of [
      "access-control-allow-origin",
      "access-control-allow-methods",
      "access-control-allow-headers",
      "access-control-allow-credentials",
    ]) {
      expect(res.headers.get(name)).toBeNull();
    }
  });
});

describe("input validation", () => {
  // Every route, including the read API (#5), which takes no query parameters.
  const ROUTES = ["/health", "/launches", "/launches/1"];

  it("answers 405 with the allowed method for a method the route does not accept", async () => {
    for (const route of ROUTES) {
      const res = await get(route, "203.0.113.50", { method: "POST", body: "{}" });
      expect(res.status, route).toBe(405);
      expect(res.headers.get("allow"), route).toBe("GET");
    }
  });

  it("answers 400 to a query parameter the route does not accept", async () => {
    for (const route of ROUTES) {
      const res = await get(`${route}?lat=51.5`, "203.0.113.51");
      expect(res.status, route).toBe(400);
    }
  });

  it("still answers 404 to an unknown path, whatever the method", async () => {
    const res = await get("/nope", "203.0.113.52", { method: "DELETE" });
    expect(res.status).toBe(404);
  });
});
