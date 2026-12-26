// Counts of what the Worker did (src/metrics.ts, docs/metrics.md). Every dataset here is a fake that
// records what the Worker wrote; nothing is sent to Cloudflare. Launch Library 2 is a fake too.
import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { createHandler } from "../src/index";
import { runTick } from "../src/ll2/poller";
import type { Publish } from "../src/push/publisher";
import { parseSettings } from "../src/ll2/settings";
import { ACTIVITY, agentFor, errorClass, metricsFor, noMetrics, type MetricPoint, type Metrics } from "../src/metrics";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

interface Written {
  indexes?: string[];
  blobs?: (string | null)[];
  doubles?: number[];
}
function fakeDataset() {
  const written: Written[] = [];
  return { written, dataset: { writeDataPoint: (p: Written) => void written.push(p) } as unknown as AnalyticsEngineDataset };
}
function recorder() {
  const points: MetricPoint[] = [];
  const metrics: Metrics = { record: (p) => void points.push(p) };
  return { points, metrics };
}

describe("a data point", () => {
  it("is one counted Activity: its type, its Agent, what it used, the outcome and the count", () => {
    const { written, dataset } = fakeDataset();
    metricsFor({ METRICS: dataset, VERSION: "abc1234" }).record({ activity: ACTIVITY.ll2Call, used: "sweep", outcome: "200" });
    expect(written).toEqual([{ indexes: ["rj:Ll2Call"], blobs: ["rocket-junkie-backend@abc1234", "sweep", "200"], doubles: [1] }]);
  });

  it("names the labelled fallback `dev` when no version is injected", () => {
    expect(agentFor({})).toBe("rocket-junkie-backend@dev");
    expect(agentFor({ VERSION: "" })).toBe("rocket-junkie-backend@dev");
  });

  it("carries a count, and records nothing for a count of zero or less", () => {
    const { written, dataset } = fakeDataset();
    const metrics = metricsFor({ METRICS: dataset });
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "sent", count: 3 });
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "failed", count: 0 });
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "failed", count: -1 });
    metrics.record({ activity: ACTIVITY.pushSend, used: "launch-change", outcome: "failed", count: Number.NaN });
    expect(written.map((w) => w.doubles)).toEqual([[3]]);
  });

  it("keeps every label short", () => {
    const { written, dataset } = fakeDataset();
    metricsFor({ METRICS: dataset }).record({ activity: ACTIVITY.error, used: "x".repeat(500), outcome: "y".repeat(500) });
    expect(written[0].blobs?.[1]).toHaveLength(64);
    expect(written[0].blobs?.[2]).toHaveLength(64);
  });
});

describe("counting is best effort", () => {
  it("counts nothing, and does not fail, without the binding", () => {
    expect(() => metricsFor({}).record({ activity: ACTIVITY.error, used: "scheduled", outcome: "Error" })).not.toThrow();
    expect(metricsFor({})).toBe(noMetrics);
  });

  it("does not fail when the dataset throws", () => {
    const dataset = {
      writeDataPoint() {
        throw new Error("Analytics Engine is down");
      },
    } as unknown as AnalyticsEngineDataset;
    expect(() => metricsFor({ METRICS: dataset }).record({ activity: ACTIVITY.error, used: "scheduled", outcome: "Error" })).not.toThrow();
  });

  it("turns counting off for an env that cannot be read", () => {
    const unreadable = {
      get METRICS(): never {
        throw new Error("unreadable");
      },
    };
    expect(metricsFor(unreadable)).toBe(noMetrics);
  });

  it("reduces whatever was thrown to a class name", () => {
    expect(errorClass(new TypeError("secret message"))).toBe("TypeError");
    expect(errorClass("a string")).toBe("unknown");
    expect(errorClass(null)).toBe("unknown");
  });
});

const T0 = Date.parse("2026-12-10T12:00:00Z");
const baseEnv = {
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_API_KEY: "test-key",
  LL2_CALLS_PER_HOUR: "10000",
  LL2_HOT_INTERVAL_MINUTES: "1",
  LL2_IDLE_INTERVAL_MINUTES: "1",
};

// D1 storage is shared by the tests in a file, and a refused call stores a backoff, so each test starts empty.
beforeEach(async () => {
  const tables = ["launch_timeline", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await env.DB.batch([...tables.map((t) => env.DB.prepare(`DELETE FROM ${t}`)), env.DB.prepare("DELETE FROM sqlite_sequence")]);
});

describe("Launch Library 2 calls", () => {
  const tick = (fetchFake: typeof fetch, metrics: Metrics, now = T0) =>
    runTick({ db: env.DB, settings: parseSettings(baseEnv), fetch: fetchFake, now: () => now, metrics, log: () => {} });
  const page = (results: unknown[] = upcoming.results) => Response.json({ count: results.length, next: null, previous: null, results });
  const calls = (points: MetricPoint[]) => points.filter((p) => p.activity === ACTIVITY.ll2Call);

  it("counts each call by kind and by the status LL2 answered", async () => {
    const { points, metrics } = recorder();
    await tick((async () => page()) as typeof fetch, metrics);
    expect(calls(points).length).toBeGreaterThan(0);
    for (const call of calls(points)) {
      expect(["incremental", "sweep", "lookup"]).toContain(call.used);
      expect(call.outcome).toBe("200");
    }
  });

  it("counts a call LL2 refused, with the status", async () => {
    const { points, metrics } = recorder();
    await tick((async () => new Response("slow down", { status: 429 })) as typeof fetch, metrics);
    expect(calls(points).map((p) => p.outcome)).toEqual(["429"]);
  });

  it("counts a call that got no answer as `network`, never with the failure's message", async () => {
    const { points, metrics } = recorder();
    await tick((async () => Promise.reject(new TypeError("fetch failed: https://ll.thespacedevs.com/?api_key=secret"))) as typeof fetch, metrics);
    expect(calls(points).map((p) => p.outcome)).toEqual(["network"]);
    // The message of a failed fetch can carry the URL, so nothing but the word `network` is kept.
    expect(JSON.stringify(points)).not.toContain("secret");
  });

  it("counts the push messages a tick sent and the ones that failed", async () => {
    const { points, metrics } = recorder();
    const launch = (net: string) => ({ ...structuredClone(upcoming.results[0]), net, window_start: net, window_end: net });
    const run = (now: number, net: string, publish?: Publish) =>
      runTick({ db: env.DB, settings: parseSettings(baseEnv), fetch: (async () => page([launch(net)])) as typeof fetch, now: () => now, metrics, publish, log: () => {} });
    await run(Date.parse("2026-11-30T12:00:00Z"), "2026-12-05T10:00:00Z");
    // The Target time moves: one change, one message, and the fake publisher says one was sent and two failed.
    const report = await run(Date.parse("2026-12-01T12:00:00Z"), "2026-12-05T14:00:00Z", async () => ({ sent: 1, failed: 2 }));
    expect(report.push).toEqual({ detected: 1, sent: 1, failed: 2, kinds: { "target-time": { sent: 1, failed: 0 } } });
    const push = points.filter((p) => p.activity === ACTIVITY.pushSend && (p.count ?? 1) > 0);
    expect(push).toEqual([
      { activity: "rj:PushSend", used: "launch-change", outcome: "sent", count: 1 },
      { activity: "rj:PushSend", used: "launch-change", outcome: "failed", count: 2 },
      // The same message by what it was about, so the dataset can tell a "stream live" from a time move.
      { activity: "rj:PushSend", used: "change:target-time", outcome: "sent", count: 1 },
    ]);
  });
});

describe("errors", () => {
  const ip = "203.0.113.77";
  const userAgent = "SecretAgent/9.9";

  function failingEnv(dataset: AnalyticsEngineDataset) {
    return {
      ...env,
      METRICS: dataset,
      VERSION: "abc1234",
      // The rate limiter is the first thing a request touches, so the failure happens as a request does.
      CLIENT_LIMITER: {
        limit(): never {
          throw new RangeError(`lookup failed for ${ip} (${userAgent})`);
        },
      },
    } as unknown as Cloudflare.Env;
  }

  it("counts an unexpected error by route and class, without anything the request carried", async () => {
    const { written, dataset } = fakeDataset();
    const res = await createHandler().fetch(
      new Request("https://example.com/launches?lat=28.5&lon=-80.6", { headers: { "CF-Connecting-IP": ip, "User-Agent": userAgent } }),
      failingEnv(dataset),
    );
    expect(res.status).toBe(500);
    expect(written).toEqual([{ indexes: ["rj:Error"], blobs: ["rocket-junkie-backend@abc1234", "/launches", "RangeError"], doubles: [1] }]);
    const everything = JSON.stringify(written);
    for (const value of [ip, userAgent, "lookup failed", "28.5", "-80.6"]) expect(everything).not.toContain(value);
  });

  it("counts a request path as the route pattern, never the path", async () => {
    const { written, dataset } = fakeDataset();
    await createHandler().fetch(new Request("https://example.com/launches/12345", { headers: { "CF-Connecting-IP": ip } }), failingEnv(dataset));
    expect(written[0].blobs?.[1]).toBe("/launches/:id");
  });

  it("does not count a request that succeeds", async () => {
    const { written, dataset } = fakeDataset();
    const res = await createHandler().fetch(new Request("https://example.com/health"), { ...env, METRICS: dataset } as Cloudflare.Env);
    expect(res.status).toBe(200);
    expect(written).toEqual([]);
  });

  it("still answers when counting fails", async () => {
    const dataset = {
      writeDataPoint() {
        throw new Error("Analytics Engine is down");
      },
    } as unknown as AnalyticsEngineDataset;
    const res = await createHandler().fetch(new Request("https://example.com/health", { headers: { "CF-Connecting-IP": ip } }), failingEnv(dataset));
    expect(res.status).toBe(500);
    expect(await res.text()).toBe("Internal error");
  });

  it("counts a scheduled run whose settings are unusable, then fails it as before", async () => {
    const { written, dataset } = fakeDataset();
    const waiting: Promise<unknown>[] = [];
    const ctx = { waitUntil: (p: Promise<unknown>) => waiting.push(p), passThroughOnException() {}, props: {} } as unknown as ExecutionContext;
    // An empty CONTACT_URL makes the settings invalid, which stops polling (docs/security.md).
    const scheduled = createHandler().scheduled(
      {} as ScheduledController,
      { ...env, METRICS: dataset, VERSION: "abc1234", CONTACT_URL: "" } as unknown as Cloudflare.Env,
      ctx,
    );
    await expect(scheduled).rejects.toThrow();
    expect(written.map((w) => [w.indexes?.[0], w.blobs?.[1]])).toEqual([["rj:Error", "scheduled"]]);
  });
});
