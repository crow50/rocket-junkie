// Scrub inference through the poller (#6): sequences of LL2 observations served by a fake LL2 to
// runTick. Every sequence is SYNTHETIC, built by hand from the synthetic `upcoming-normal.json`
// Launch 1 with its target time, window and status overridden. There is no recorded LL2 history.
import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { getPreviousChain, listFacts, liveLaunchForSource, type Launch, type Stored } from "../src/domain";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

const db = env.DB;
const SOURCE = "00000000-0000-4000-8000-000000000001";
const baseEnv = {
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  // Poll on every tick, with budget to spare, so each observation below is a real poll.
  LL2_CALLS_PER_HOUR: "10000",
  LL2_HOT_INTERVAL_MINUTES: "1",
  LL2_IDLE_INTERVAL_MINUTES: "1",
};

const GO = { id: 1, name: "Go for Launch", abbrev: "Go", description: "Go for Launch." };
const STATUSES: Record<string, typeof GO> = {
  go: GO,
  hold: { id: 5, name: "On Hold", abbrev: "Hold", description: "On Hold." },
  inFlight: { id: 6, name: "Launch in Flight", abbrev: "In Flight", description: "Launch in Flight." },
  success: { id: 3, name: "Launch Successful", abbrev: "Success", description: "Launch Successful." },
};

/** Synthetic LL2 Launch 1 at a target time (instantaneous window unless given), status and precision. */
function ll2(net: string, opts: { windowEnd?: string | null; status?: keyof typeof STATUSES; precision?: string; name?: string } = {}) {
  const base = structuredClone(upcoming.results[0]) as Record<string, unknown>;
  return {
    ...base,
    name: opts.name ?? base.name,
    net,
    window_start: net,
    window_end: opts.windowEnd === undefined ? net : opts.windowEnd,
    net_precision: { id: 1, name: opts.precision ?? "Minute", abbrev: "MIN", description: "" },
    status: STATUSES[opts.status ?? "go"],
  };
}

/** A fake LL2 whose upcoming feed (incremental and sweep) and lookup by id serve `feed`. */
function harness(settingsEnv: Record<string, string> = {}) {
  let clock = 0;
  let feed: unknown[] = [];
  let lookup: unknown = undefined;
  const page = () => Response.json({ count: feed.length, next: null, previous: null, results: feed });
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname === "/2.3.0/launches/upcoming/") return page();
    if (url.pathname === `/2.3.0/launches/${SOURCE}/`) {
      return lookup === undefined ? Response.json({ detail: "Not found" }, { status: 404 }) : Response.json(lookup);
    }
    return new Response("unexpected", { status: 400 });
  }) as typeof fetch;
  const settings = parseSettings({ ...baseEnv, ...settingsEnv });
  const tick = () => runTick({ db, settings, fetch: fetchFake, now: () => clock, log: () => {} });
  return {
    /** Poll at `at` while LL2 shows `launches` in its upcoming feed. */
    async observe(at: string, ...launches: unknown[]) {
      clock = Date.parse(at);
      feed = launches;
      const report = await tick();
      expect(report.error, report.error).toBeUndefined();
      expect([report.incremental, report.sweep]).toContain("ok");
      return report;
    },
    /**
     * At `at` a sweep finds LL2's feed empty, and a minute later the absent Launch is looked up by
     * id, which serves `found`. Needs a sweep on every tick (LL2_SWEEP_INTERVAL_MINUTES: "1").
     */
    async lookUp(at: string, found: unknown) {
      clock = Date.parse(at);
      feed = [];
      lookup = found;
      expect((await tick()).absentFlagged).toBe(1);
      clock += 60_000;
      const report = await tick();
      expect(report.lookupsDone).toBe(1);
      return report;
    },
    tick(at: string) {
      clock = Date.parse(at);
      return tick();
    },
  };
}

/** Empty every table, children first, and restart ids so a replay gets the same ones. */
async function reset() {
  const tables = ["launch_timeline", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch([...tables.map((t) => db.prepare(`DELETE FROM ${t}`)), db.prepare("DELETE FROM sqlite_sequence")]);
}
beforeEach(reset);

const live = async () => (await liveLaunchForSource(db, SOURCE))!;
const scrubFacts = async (launch: Stored<Launch>) =>
  (await listFacts(db, { type: "launch", id: launch.item.id })).filter((f) => f.item.key === "status" && f.item.value === "Scrubbed");
const chainIds = async () => (await getPreviousChain(db, (await live()).item.id)).map((l) => l.item.id);

describe("an inferred scrub forks the next try (synthetic sequence)", () => {
  it("marks the held try Scrubbed, freezes it, and creates the next try referring back to it", async () => {
    const h = harness();
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    const first = await live();

    await h.observe("2026-12-05T07:30:00Z", ll2("2026-12-06T10:00:00Z"));
    const next = await live();

    expect(next.item.id).not.toBe(first.item.id);
    expect(next.item).toMatchObject({ targetTime: "2026-12-06T10:00:00Z", sourceId: SOURCE, padId: first.item.padId });
    expect(await chainIds()).toEqual([next.item.id, first.item.id]);

    const [scrub] = await scrubFacts(first);
    // Derived from the stored try (its target and window), with the new LL2 assertion as its source.
    expect(scrub.provenance).toEqual({
      class: "Derived",
      agent: { kind: "rule", name: "scrub-inference", version: "1" },
      method: "target-time-moved",
      retrievedAt: "2026-12-05T07:30:00.000Z",
      sourceUrl: `https://ll.thespacedevs.com/2.3.0/launches/${SOURCE}/`,
      derivedFrom: [first.entityId],
    });
    expect(scrub.item.evidence).toBe(
      "Scrub inferred: moved to Dec 6 2026, 10:00 UTC, 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
    );
    expect(await scrubFacts(next)).toEqual([]);
  });
});

describe("the worked scenarios through polls (synthetic sequences)", () => {
  const TARGET = "2026-12-05T10:00:00Z";

  async function scenario(seenAt: string, movedTo: string, settingsEnv: Record<string, string> = {}) {
    const h = harness(settingsEnv);
    await h.observe("2026-11-30T12:00:00Z", ll2(TARGET));
    const first = await live();
    await h.observe(seenAt, ll2(movedTo));
    return { first, now: await live() };
  }

  it.each([
    ["a recycle", "2026-12-05T09:55:00Z", "2026-12-05T10:15:00Z"],
    ["an early delay", "2026-12-01T10:00:00Z", "2026-12-08T10:00:00Z"],
    ["a same-day short move", "2026-12-05T08:00:00Z", "2026-12-05T12:00:00Z"],
  ])("%s moves the target time of the same Launch and forks nothing", async (_, seenAt, movedTo) => {
    const { first, now } = await scenario(seenAt, movedTo);
    expect(now.item.id).toBe(first.item.id);
    expect(now.item.targetTime).toBe(movedTo);
    expect(await scrubFacts(now)).toEqual([]);
    expect(await chainIds()).toEqual([first.item.id]);
  });

  it.each([
    ["an early call-off", "2026-12-05T07:30:00Z", "2026-12-06T10:00:00Z"],
    ["an abort at T-0", "2026-12-05T10:05:00Z", "2026-12-06T10:20:00Z"],
  ])("%s scrubs the held try and forks the next", async (_, seenAt, movedTo) => {
    const { first, now } = await scenario(seenAt, movedTo);
    expect(now.item.id).not.toBe(first.item.id);
    expect(now.item.targetTime).toBe(movedTo);
    expect(await scrubFacts(first)).toHaveLength(1);
    expect(await chainIds()).toEqual([now.item.id, first.item.id]);
  });

  it("changing M changes the outcome of a borderline move", async () => {
    // 8 h beyond the window end: a scrub with M at 6 h, a delay with M at 10 h.
    expect((await scenario("2026-12-05T09:00:00Z", "2026-12-05T18:00:00Z")).now.item.targetTime).toBe("2026-12-05T18:00:00Z");
    expect(await chainIds()).toHaveLength(2);
    await reset();
    const wider = await scenario("2026-12-05T09:00:00Z", "2026-12-05T18:00:00Z", { LL2_SCRUB_MARGIN_MINUTES: "600" });
    expect(wider.now.item.id).toBe(wider.first.item.id);
  });

  it("a move seen while LL2 reports liftoff does not scrub", async () => {
    const h = harness();
    await h.observe("2026-11-30T12:00:00Z", ll2(TARGET));
    const first = await live();
    await h.observe("2026-12-05T10:01:00Z", ll2("2026-12-06T10:00:00Z", { status: "inFlight" }));
    expect((await live()).item.id).toBe(first.item.id);
    expect(await scrubFacts(first)).toEqual([]);
  });

  it("an overdue Launch with no move gets no scrub and no fork", async () => {
    const h = harness();
    await h.observe("2026-11-30T12:00:00Z", ll2(TARGET));
    const first = await live();
    await h.observe("2026-12-05T18:00:00Z", ll2(TARGET));
    await h.observe("2026-12-06T18:00:00Z", ll2(TARGET));
    expect((await live()).item.id).toBe(first.item.id);
    expect(await scrubFacts(first)).toEqual([]);
  });
});

const DATA_TABLES = ["prov_agent", "prov_activity", "prov_entity", "prov_derivation", "pad", "launch",
  "launch_history", "launch_previous", "fact", "launch_poll_state"];
async function snapshot() {
  const out: Record<string, unknown[]> = {};
  for (const t of DATA_TABLES) out[t] = (await db.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all()).results;
  return out;
}

describe("chains, freezing and idempotency (synthetic sequences)", () => {
  /** A scrubbed Dec 5, then B scrubbed Dec 6, then C. Each step is polled twice. */
  const CHAIN: [string, ReturnType<typeof ll2>][] = [
    ["2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z")],
    ["2026-12-05T07:30:00Z", ll2("2026-12-06T10:00:00Z")],
    ["2026-12-06T09:00:00Z", ll2("2026-12-07T10:00:00Z")],
  ];

  it("a chain of scrubs links every try back to the first, each earlier try frozen", async () => {
    const h = harness();
    const tries: Stored<Launch>[] = [];
    for (const [at, launch] of CHAIN) {
      await h.observe(at, launch);
      tries.push(await live());
    }
    const [a, b, c] = tries;
    expect(new Set([a.item.id, b.item.id, c.item.id]).size).toBe(3);
    expect(await chainIds()).toEqual([c.item.id, b.item.id, a.item.id]);
    expect(await scrubFacts(a)).toHaveLength(1);
    expect(await scrubFacts(b)).toHaveLength(1);
    expect(await scrubFacts(c)).toEqual([]);
    expect((await liveLaunchForSource(db, SOURCE))!.item.targetTime).toBe("2026-12-07T10:00:00Z");
    for (const t of [a, b]) {
      const stored = await getPreviousChain(db, t.item.id);
      expect(stored[0].item).toEqual(t.item); // frozen exactly as it was when scrubbed
    }
  });

  it("polling the same LL2 state again changes nothing: no double fork, ids stable", async () => {
    const h = harness();
    for (const [at, launch] of CHAIN) {
      await h.observe(at, launch);
      const before = await snapshot();
      await h.observe(new Date(Date.parse(at) + 60_000).toISOString(), launch);
      await h.observe(new Date(Date.parse(at) + 120_000).toISOString(), launch);
      expect(await snapshot()).toEqual(before);
    }
  });

  it("replaying a sequence from empty yields an identical result", async () => {
    const replay = async () => {
      await reset();
      const h = harness();
      for (const [at, launch] of CHAIN) await h.observe(at, launch);
      return snapshot();
    };
    expect(await replay()).toEqual(await replay());
  });

  it("after a fork, later LL2 updates apply only to the new try", async () => {
    const h = harness();
    await h.observe(CHAIN[0][0], CHAIN[0][1]);
    const first = await live();
    await h.observe(CHAIN[1][0], CHAIN[1][1]);
    const next = await live();
    await h.observe("2026-12-05T12:00:00Z", ll2("2026-12-06T10:30:00Z", { status: "hold", name: "Renamed" }));

    expect((await live()).item).toMatchObject({ id: next.item.id, targetTime: "2026-12-06T10:30:00Z", status: "On Hold", name: "Renamed" });
    const [, frozen] = await getPreviousChain(db, next.item.id);
    expect(frozen.item).toEqual(first.item);
  });
});

describe("a move to a Month or coarser target (synthetic sequences)", () => {
  it("a move to an in-window Month target scrubs the held try and forks at Month precision", async () => {
    const h = harness();
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    const first = await live();
    await h.observe("2026-12-05T07:30:00Z", ll2("2027-01-01T00:00:00Z", { precision: "Month" }));
    const next = await live();
    expect(next.item).toMatchObject({ targetTime: "2027-01-01T00:00:00Z", targetTimePrecision: "Month" });
    expect(await chainIds()).toEqual([next.item.id, first.item.id]);
    const [scrub] = await scrubFacts(first);
    expect(scrub.item.evidence).toBe(
      "Scrub inferred: moved to Jan 2027 (Month), 2 h 30 min before the target of Dec 5 2026, 10:00 UTC",
    );
  });

  it("a move coarser than Month scrubs now; the next try waits for a Month-or-finer target in the window", async () => {
    const h = harness();
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    const first = await live();
    await h.observe("2026-12-05T07:30:00Z", ll2("2026-12-31T00:00:00Z", { precision: "Year" }));
    expect((await live()).item).toEqual(first.item); // no next try yet; the scrubbed try stays frozen
    expect(await scrubFacts(first)).toHaveLength(1);

    await h.observe("2026-12-06T12:00:00Z", ll2("2026-12-31T00:00:00Z", { precision: "Year" }));
    expect((await live()).item.id).toBe(first.item.id);

    await h.observe("2026-12-07T12:00:00Z", ll2("2026-12-20T14:00:00Z"));
    const next = await live();
    expect(next.item).toMatchObject({ targetTime: "2026-12-20T14:00:00Z", targetTimePrecision: "Minute" });
    expect(await chainIds()).toEqual([next.item.id, first.item.id]);
    expect(await scrubFacts(first)).toHaveLength(1);
  });

  it("a scrubbed try waiting for its next try does not keep polling hot", async () => {
    const h = harness();
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    await h.observe("2026-12-05T07:30:00Z", ll2("2026-12-31T00:00:00Z", { precision: "Year" }));
    expect((await h.tick("2026-12-05T12:00:00Z")).hot).toBe(false);
  });

  it("a coarser-than-Month move seen through a lookup by id scrubs the same way", async () => {
    const h = harness({ LL2_SWEEP_INTERVAL_MINUTES: "1" });
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    const first = await live();
    await h.lookUp("2026-12-05T07:30:00Z", ll2("2027-06-01T00:00:00Z", { precision: "Quarter 2" }));
    expect((await live()).item).toEqual(first.item);
    const [scrub] = await scrubFacts(first);
    expect(scrub.provenance).toMatchObject({ class: "Derived", agent: { name: "scrub-inference", version: "1" } });
    expect(scrub.item.evidence).toBe(
      "Scrub inferred: moved to 2027 (Quarter 2), 2 h 29 min before the target of Dec 5 2026, 10:00 UTC",
    );

    await h.observe("2026-12-08T12:00:00Z", ll2("2026-12-21T09:00:00Z"));
    const next = await live();
    expect(next.item.targetTime).toBe("2026-12-21T09:00:00Z");
    expect(await chainIds()).toEqual([next.item.id, first.item.id]);
  });

  it("an in-window move seen through a lookup by id forks the next try", async () => {
    const h = harness({ LL2_SWEEP_INTERVAL_MINUTES: "1" });
    await h.observe("2026-12-04T12:00:00Z", ll2("2026-12-05T10:00:00Z"));
    const first = await live();
    await h.lookUp("2026-12-05T07:30:00Z", ll2("2026-12-06T10:00:00Z"));
    const next = await live();
    expect(next.item.id).not.toBe(first.item.id);
    expect(await chainIds()).toEqual([next.item.id, first.item.id]);
  });
});
