import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { runTick, type TickReport } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import realPrevious from "./fixtures/ll2/captured/events/events-previous-normal.json";
import realUpcoming from "./fixtures/ll2/captured/events/events-upcoming-detailed.json";
import launches from "./fixtures/ll2/synthetic/upcoming-normal.json";

// The Events step of the poller tick (#28): cadence, the shared call budget and backoff, replays, and the stored
// copy's ageing. A fake LL2 serves the REAL 21 December captures; the clock is injected.

const db = env.DB;
const MIN = 60_000;
const HOUR = 60 * MIN;
const at = (iso: string) => Date.parse(iso);
const base = { APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "test-key", LL2_CALLS_PER_HOUR: "60", EVENTS_POLLING: "on" };
const settings = parseSettings(base);

/** Two Launches only, so a tick stays inside the Worker's per-invocation query budget. */
const small = { count: 1, next: null, previous: null, results: launches.results.filter((r) => r.id.endsWith("000000000008")) };

function fake(over: { events?: () => Response } = {}) {
  const calls: string[] = [];
  const impl = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    calls.push(url.pathname + url.search);
    if (url.pathname === "/2.3.0/launches/upcoming/") return Response.json(small);
    if (url.pathname === "/2.3.0/events/upcoming/") return over.events ? over.events() : Response.json(realUpcoming);
    if (url.pathname === "/2.3.0/events/previous/") return Response.json(realPrevious);
    return Response.json({}, { status: 404 });
  }) as typeof fetch;
  return { calls, impl, eventCalls: () => calls.filter((c) => c.includes("/events/")) };
}

const tick = (f: ReturnType<typeof fake>, now: number, s = settings): Promise<TickReport> => runTick({ db, settings: s, fetch: f.impl, now: () => now, log: () => {} });
const state = async (key: string) => db.prepare("SELECT value FROM poll_state WHERE key = ?").bind(key).first<string>("value");
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<number>("version"))!;
const count = async (table: string) => (await db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).first<number>("n"))!;

beforeEach(async () => {
  const tables = ["event_reference", "event_stream", "event_launch", "event", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous",
    "attachment_field", "attachment", "fact", "launch", "pad", "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
});

describe("fetching Events", () => {
  it("fetches the upcoming Events at detailed level and the recent ones at normal level, and stores them", async () => {
    const f = fake();
    const report = await tick(f, at("2026-12-21T10:00:00Z"));

    expect(f.eventCalls()).toEqual([
      expect.stringMatching(/^\/2\.3\.0\/events\/upcoming\/\?mode=detailed&limit=100&ordering=date&date__lte=/),
      "/2.3.0/events/previous/?mode=normal&limit=40&ordering=-date",
    ]);
    expect(report.events).toMatchObject({ outcome: "ok", upcoming: { inserted: 4 }, previous: { inserted: 0, unchanged: 2 } });
    expect(await count("event")).toBe(4);
    expect(await count("event_stream")).toBeGreaterThan(0);
  });

  it("is hot, every five minutes, while an Event with an hour-or-better date is within two hours of now", async () => {
    const f = fake();
    await tick(f, at("2026-12-21T10:00:00Z")); // the relocation is at 11:20
    expect(await state("events_next_at")).toBe("2026-12-21T10:05:00.000Z");

    await tick(f, at("2026-12-21T10:03:00Z"));
    expect(f.eventCalls()).toHaveLength(2); // nothing more: not due

    await tick(f, at("2026-12-21T10:05:00Z"));
    expect(f.eventCalls()).toHaveLength(4);
  });

  it("is idle, about hourly, when no Event is near", async () => {
    const f = fake();
    await tick(f, at("2026-12-19T10:00:00Z")); // two days before: the relocation is far off
    expect(await state("events_next_at")).toBe("2026-12-19T11:00:00.000Z");
  });

  it("is hot while a webcast is live, whatever the date", async () => {
    const live = structuredClone(realUpcoming);
    live.results.find((e) => e.id === 384)!.webcast_live = true; // a Day-precision Flyby
    const f = fake({ events: () => Response.json(live) });
    await tick(f, at("2026-12-19T10:00:00Z"));
    expect(await state("events_next_at")).toBe("2026-12-19T10:05:00.000Z");
  });

  it("replays a response without writing: the same rows and the same read version", async () => {
    const f = fake();
    await tick(f, at("2026-12-21T10:00:00Z"));
    const before = await version();
    const rows = (await db.prepare("SELECT * FROM event ORDER BY id").all()).results;

    const report = await tick(f, at("2026-12-21T10:05:00Z"));

    expect(report.events).toMatchObject({ outcome: "ok", upcoming: { inserted: 0, updated: 0, unchanged: 4 } });
    expect((await db.prepare("SELECT * FROM event ORDER BY id").all()).results).toEqual(rows);
    // The Launch poll's own freshness does not bump it either; nothing the API reads changed.
    expect(await version()).toBe(before);
  });
});

describe("the shared budget and backoff", () => {
  it("makes no call, and tries again in ten minutes, when the budget has no room", async () => {
    const f = fake();
    const tight = parseSettings({ ...base, LL2_CALLS_PER_HOUR: "1" });

    const report = await tick(f, at("2026-12-21T10:00:00Z"), tight);

    expect(f.eventCalls()).toEqual([]);
    expect(report.events).toEqual({ outcome: "budget" });
    expect(await state("events_next_at")).toBe("2026-12-21T10:10:00.000Z");
    expect(await count("event")).toBe(0);
  });

  it("counts its calls against the same hourly budget as the Launch poller", async () => {
    const f = fake();
    const tight = parseSettings({ ...base, LL2_CALLS_PER_HOUR: "4" });
    await tick(f, at("2026-12-21T10:00:00Z"), tight); // a sweep (1) and the Events (2)
    const used = (await db.prepare("SELECT COUNT(*) AS n FROM poll_call").first<number>("n"))!;
    expect(used).toBe(1 + f.eventCalls().length);
  });

  it("backs the whole tick off when LL2 throttles the Events call, as it does for a Launch call", async () => {
    const f = fake({ events: () => new Response("slow down", { status: 429, headers: { "Retry-After": "300" } }) });

    const report = await tick(f, at("2026-12-21T10:00:00Z"));

    expect(report.error).toMatch(/429/);
    expect(await state("backoff_until")).toBe("2026-12-21T10:05:00.000Z");
    expect(await count("event")).toBe(0);
  });

  it("does nothing when switched off", async () => {
    const f = fake();
    await tick(f, at("2026-12-21T10:00:00Z"), parseSettings({ ...base, EVENTS_POLLING: "off" }));
    expect(f.eventCalls()).toEqual([]);
    expect(await state("events_next_at")).toBeNull();
  });
});

describe("waking and ageing", () => {
  it("wakes at the moment an Event becomes hot rather than an idle interval later", async () => {
    const f = fake();
    // Two ticks so the first, heavier one has stored what a light one stores.
    await tick(f, at("2026-12-21T07:00:00Z"));
    await tick(f, at("2026-12-21T07:30:00Z"));
    // The relocation (11:20) is hot from 09:20; the next idle fetch would be at 08:30 or 09:30, and the poller's own idle poll later.
    const due = Date.parse((await state("next_due_at"))!);
    expect(due).toBeLessThanOrEqual(at("2026-12-21T09:20:00Z"));
  });

  it("makes the stored copy out of date once when an Event leaves the list, and wakes at that moment", async () => {
    const f = fake();
    await tick(f, at("2026-12-21T10:00:00Z"));
    await tick(f, at("2026-12-21T10:30:00Z"));
    // The relocation ends at 11:20 + 1 h 23 min 15 s and stays a day after that.
    const leaves = at("2026-12-21T11:20:00Z") + 4995_000 + 24 * HOUR;
    const next = Date.parse((await state("events_checked_at"))!);
    expect(next).toBe(at("2026-12-21T10:30:00Z"));

    await tick(f, leaves - 10 * MIN);
    const before = await version();
    for (const t of [leaves + 2 * MIN, leaves + 40 * MIN, leaves + 80 * MIN]) await tick(f, t);
    const bumped = await version();
    // The relocation left; the press event (15:30, 1 h 21 min) leaves a few hours later, so only one has left by now.
    expect(bumped).toBe(before + 1);

    await tick(f, leaves + 3 * HOUR);
    expect(await version()).toBe(bumped); // the press event leaves later; replays change nothing
  });
});
