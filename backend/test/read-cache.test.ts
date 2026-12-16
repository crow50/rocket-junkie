import { env, exports } from "cloudflare:workers";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import upcomingChanged from "./fixtures/ll2/synthetic/upcoming-normal-changed.json";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

// Issue #59, task 2: the read API answers from a stored copy of its body, and a conditional request
// that still holds the current copy costs one D1 row. What each request cost is read from the
// `d1` counts in its log line (task 1), so these tests are about what D1 is asked, not how.

const db = env.DB;
const T0 = Date.parse("2026-12-10T12:00:00Z");
const HOUR = 3_600_000;
const settings = parseSettings({
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_API_KEY: "test-key",
  LL2_CALLS_PER_HOUR: "60",
});

async function poll(page: unknown, now = T0) {
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname !== "/2.3.0/launches/upcoming/") return Response.json({ detail: "Not found" }, { status: 404 });
    return Response.json(page);
  }) as typeof fetch;
  await runTick({ db, settings, fetch: fetchFake, now: () => now, log: () => {} });
}

interface Usage {
  queries: number;
  rowsRead: number;
  rowsWritten: number;
}
let client = 0;
async function get(path: string, headers: Record<string, string> = {}, worker?: { env: object }) {
  client++;
  const lines: string[] = [];
  vi.spyOn(console, "log").mockImplementation((...args: unknown[]) => void lines.push(String(args[0])));
  const request = new Request(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}`, ...headers } });
  const res = worker
    ? await (await import("../src/index")).default.fetch(request, worker.env as Cloudflare.Env)
    : await exports.default.fetch(request);
  const d1 = lines.map((l) => JSON.parse(l)).find((l) => l.route)?.d1 as Usage;
  return { res, d1, body: res.status === 200 ? await res.json<any>() : null };
}

beforeEach(async () => {
  const tables = ["launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call", "read_cache"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});
afterEach(() => vi.restoreAllMocks());

describe("conditional requests", () => {
  it("answer 304 from a single D1 row and write nothing", async () => {
    await poll(upcoming);
    const etag = (await get("/launches")).res.headers.get("etag")!;
    const { res, d1 } = await get("/launches", { "If-None-Match": etag });
    expect(res.status).toBe(304);
    expect(d1.rowsRead).toBeLessThanOrEqual(1);
    expect(d1.rowsWritten).toBe(0);
  });

  it("answer 304 for a Launch's own page the same way, even before its copy is stored", async () => {
    await poll(upcoming);
    const id = (await get("/launches")).body.launches[0].id;
    const etag = (await get(`/launches/${id}`)).res.headers.get("etag")!;
    await db.prepare("DELETE FROM read_cache").run();
    const { res, d1 } = await get(`/launches/${id}`, { "If-None-Match": etag });
    expect(res.status).toBe(304);
    expect(d1.rowsRead).toBeLessThanOrEqual(1);
    expect(d1.rowsWritten).toBe(0);
  });
});

describe("a Launch that does not exist", () => {
  it("is a 404 even for a request that says it holds any copy", async () => {
    await poll(upcoming);
    const { res } = await get("/launches/999999", { "If-None-Match": "*" });
    expect(res.status).toBe(404);
  });
});

describe("the stored copy", () => {
  it("is built once, then served for a constant couple of rows, whatever the number of Launches", async () => {
    await poll(upcoming);
    const cold = await get("/launches");
    expect(cold.d1.rowsRead).toBeGreaterThan(10);
    expect(cold.d1.rowsWritten).toBe(1);

    const warm = await get("/launches");
    expect(warm.d1.rowsRead).toBeLessThanOrEqual(2);
    expect(warm.d1.rowsWritten).toBe(0);
    expect(warm.body).toEqual(cold.body);
    expect(warm.res.headers.get("etag")).toBe(cold.res.headers.get("etag"));
  });

  it("is kept for each Launch's page, and never made for a Launch that does not exist", async () => {
    await poll(upcoming);
    const id = (await get("/launches")).body.launches[0].id;
    const cold = await get(`/launches/${id}`);
    expect(cold.d1.rowsWritten).toBe(1);
    const warm = await get(`/launches/${id}`);
    expect(warm.d1.rowsRead).toBeLessThanOrEqual(2);
    expect(warm.body).toEqual(cold.body);

    const missing = await get("/launches/999999");
    expect(missing.res.status).toBe(404);
    expect(missing.d1.rowsWritten).toBe(0);
  });

  it("survives a poll that changes nothing: only dataAsOf moves, and the copy is not rebuilt", async () => {
    await poll(upcoming);
    const before = await get("/launches");
    await poll(upcoming, T0 + 2 * HOUR);

    const after = await get("/launches");
    expect(after.d1.rowsWritten).toBe(0);
    expect(after.d1.rowsRead).toBeLessThanOrEqual(2);
    expect(after.body.launches).toEqual(before.body.launches);
    expect(after.body.dataAsOf).toBe(new Date(T0 + 2 * HOUR).toISOString());
    // dataAsOf is part of the body a client holds, so its ETag moves with it.
    expect(after.res.headers.get("etag")).not.toBe(before.res.headers.get("etag"));
    expect((await get("/launches", { "If-None-Match": before.res.headers.get("etag")! })).res.status).toBe(200);
  });

  it("is rebuilt after a poll that changes the data", async () => {
    await poll(upcoming);
    const before = await get("/launches");
    await poll(upcomingChanged, T0 + HOUR);

    const after = await get("/launches");
    expect(after.d1.rowsWritten).toBe(1);
    expect(after.body.launches).not.toEqual(before.body.launches);
    expect(after.res.headers.get("etag")).not.toBe(before.res.headers.get("etag"));
  });

  it("is never served to a deploy with other settings than the one that built it", async () => {
    await poll(upcoming);
    const built = await get("/launches");
    const other = await get("/launches", {}, { env: { ...env, VERSION: "another-deploy" } });
    expect(other.d1.rowsWritten).toBe(1);
    expect(other.res.headers.get("etag")).not.toBe(built.res.headers.get("etag"));
    expect(other.body).toEqual(built.body);
  });
});
