import { env, exports } from "cloudflare:workers";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { D1Meter, meterD1 } from "../src/d1-meter";

// Issue #59, task 1: how many D1 rows each request and each tick reads and writes, counted from the
// `meta` D1 returns with every query, so the limits we are hitting can be traced to their queries.

beforeEach(async () => {
  await env.DB.prepare("DELETE FROM schema_info").run();
  await env.DB.prepare("INSERT INTO schema_info (id, note) VALUES (1, 'a'), (2, 'b'), (3, 'c')").run();
});

describe("meterD1", () => {
  it("counts the rows a query reads, whichever way its result is asked for", async () => {
    const meter = new D1Meter();
    const db = meterD1(env.DB, meter);

    await db.prepare("SELECT * FROM schema_info").all();
    expect(meter.snapshot()).toMatchObject({ queries: 1, rowsRead: 3, rowsWritten: 0 });

    expect(await db.prepare("SELECT note FROM schema_info WHERE id = ?").bind(2).first("note")).toBe("b");
    expect(await db.prepare("SELECT note FROM schema_info WHERE id = ?").bind(99).first()).toBeNull();
    expect(meter.snapshot().queries).toBe(3);
    expect(meter.snapshot().rowsRead).toBeGreaterThan(3);
  });

  it("counts the rows written by a run and by a batch", async () => {
    const meter = new D1Meter();
    const db = meterD1(env.DB, meter);

    await db.prepare("UPDATE schema_info SET note = 'x' WHERE id = 1").run();
    expect(meter.snapshot()).toMatchObject({ queries: 1, rowsWritten: 1 });

    await db.batch([
      db.prepare("UPDATE schema_info SET note = 'y' WHERE id = 2"),
      db.prepare("UPDATE schema_info SET note = 'y' WHERE id = 3"),
    ]);
    expect(meter.snapshot()).toMatchObject({ queries: 3, rowsWritten: 3 });
  });

  it("returns the same results as the database it wraps", async () => {
    const db = meterD1(env.DB, new D1Meter());
    const { results } = await db.prepare("SELECT note FROM schema_info ORDER BY id").all<{ note: string }>();
    expect(results.map((r) => r.note)).toEqual(["a", "b", "c"]);
  });
});

describe("the request log line", () => {
  afterEach(() => vi.restoreAllMocks());

  it("says how many D1 queries and rows a request used, and nothing about who sent it", async () => {
    const lines: string[] = [];
    vi.spyOn(console, "log").mockImplementation((...args: unknown[]) => void lines.push(String(args[0])));
    await exports.default.fetch("https://example.com/launches", { headers: { "CF-Connecting-IP": "198.51.100.5" } });
    const line = JSON.parse(lines.find((l) => l.includes('"route"'))!);
    expect(line).toMatchObject({ method: "GET", route: "/launches", status: 200 });
    expect(line.d1.queries).toBeGreaterThan(0);
    expect(line.d1.rowsRead).toBeGreaterThanOrEqual(0);
    expect(typeof line.d1.rowsWritten).toBe("number");
    expect(lines.join("\n")).not.toContain("198.51.100.5");
  });

  it("is absent for a route that never touches D1", async () => {
    const lines: string[] = [];
    vi.spyOn(console, "log").mockImplementation((...args: unknown[]) => void lines.push(String(args[0])));
    await exports.default.fetch("https://example.com/health", { headers: { "CF-Connecting-IP": "198.51.100.6" } });
    expect(JSON.parse(lines.find((l) => l.includes('"route"'))!).d1).toBeUndefined();
  });
});
