// Changes found while polling become push messages (issue #17). Sequences are SYNTHETIC, built by hand
// from the synthetic `upcoming-normal.json` Launch 1 (Pad 80, agency 121), served by a fake LL2 to
// runTick; the publisher is a fake, so nothing is sent anywhere.
import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { liveLaunchForSource } from "../src/domain";
import { DEFAULT_NORMALIZERS, type Normalizer } from "../src/ll2/normalizers";
import { runTick, type TickReport } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import { launchUpdateMessage, topicsFor, type PushChange } from "../src/push/message";
import upcoming from "./fixtures/ll2/synthetic/upcoming-normal.json";

const db = env.DB;
const SOURCE = "00000000-0000-4000-8000-000000000001";
const baseEnv = {
  APP_NAME: "RocketJunkie",
  VERSION: "test",
  CONTACT_URL: "https://example.org/contact",
  LL2_CALLS_PER_HOUR: "10000",
  LL2_HOT_INTERVAL_MINUTES: "1",
  LL2_IDLE_INTERVAL_MINUTES: "1",
};
const STATUS = {
  go: { id: 1, name: "Go for Launch", abbrev: "Go", description: "" },
  hold: { id: 5, name: "On Hold", abbrev: "Hold", description: "" },
};

/** Synthetic LL2 Launch 1. */
function ll2(net: string, opts: { status?: keyof typeof STATUS; precision?: string; live?: boolean } = {}) {
  const base = structuredClone(upcoming.results[0]) as Record<string, unknown>;
  return {
    ...base,
    net,
    window_start: net,
    window_end: net,
    net_precision: { id: 1, name: opts.precision ?? "Minute", abbrev: "MIN", description: "" },
    status: STATUS[opts.status ?? "go"],
    webcast_live: opts.live ?? false,
  };
}

type Publish = (changes: PushChange[]) => Promise<{ sent: number; failed: number }>;

function harness(publish?: Publish, normalizers?: Normalizer[]) {
  let clock = 0;
  let feed: unknown[] = [];
  const published: PushChange[][] = [];
  const fetchFake = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname === "/2.3.0/launches/upcoming/") return Response.json({ count: feed.length, next: null, previous: null, results: feed });
    return Response.json({ detail: "Not found" }, { status: 404 });
  }) as typeof fetch;
  const settings = parseSettings(baseEnv);
  const deps = publish
    ? async (changes: PushChange[]) => {
        published.push(changes);
        return publish(changes);
      }
    : undefined;
  return {
    published,
    /** Every message sent, flattened. */
    get sent() {
      return published.flat();
    },
    async observe(at: string, ...launches: unknown[]): Promise<TickReport> {
      clock = Date.parse(at);
      feed = launches;
      const report = await runTick({ db, settings, fetch: fetchFake, now: () => clock, log: () => {}, publish: deps, normalizers });
      expect(report.error, report.error).toBeUndefined();
      return report;
    },
  };
}

const ok: Publish = async (changes) => ({ sent: changes.length, failed: 0 });

beforeEach(async () => {
  const tables = ["launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch([...tables.map((t) => db.prepare(`DELETE FROM ${t}`)), db.prepare("DELETE FROM sqlite_sequence")]);
});

const TARGET = "2026-12-05T10:00:00Z";
const FIRST = "2026-11-30T12:00:00Z";

describe("what a poll sends", () => {
  it("sends nothing for a Launch seen for the first time", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));

    expect(h.sent).toEqual([]);
  });

  it("sends one message when the Target time moves, with the new time, Pad and agency", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    const report = await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));

    expect(h.sent).toHaveLength(1);
    const [change] = h.sent;
    expect(change.kinds).toEqual(["target-time"]);
    expect(change.launch).toMatchObject({ name: "Falcon 9 Block 5 | Starlink Group 12-1", targetTime: "2026-12-05T14:00:00Z", status: "Go for Launch" });
    expect(change.launch.id).toBe((await liveLaunchForSource(db, SOURCE))!.item.id);
    expect(topicsFor(change)).toEqual(["all", "pad-80", "agency-121"]);
    expect(report.push).toEqual({ detected: 1, sent: 1, failed: 0 });
  });

  it("sends one message for a move and a status change together", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z", { status: "hold" }));

    expect(h.sent.map((c) => c.kinds)).toEqual([["target-time", "status"]]);
    expect(h.sent[0].launch.status).toBe("On Hold");
  });

  it("sends nothing more when the same observation arrives again", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));
    await h.observe("2026-12-01T12:01:00Z", ll2("2026-12-05T14:00:00Z"));
    await h.observe("2026-12-01T12:02:00Z", ll2("2026-12-05T14:00:00Z"));

    expect(h.sent).toHaveLength(1);
  });

  it("sends one message when the webcast goes live, and none while it stays live", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    await h.observe("2026-12-05T09:00:00Z", ll2(TARGET, { live: true }));
    await h.observe("2026-12-05T09:05:00Z", ll2(TARGET, { live: true }));

    expect(h.sent.map((c) => c.kinds)).toEqual([["stream-live"]]);
  });

  it("sends one message when the webcast ends, and a second go-live after a drop sends a new live message", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    await h.observe("2026-12-05T09:00:00Z", ll2(TARGET, { live: true }));
    await h.observe("2026-12-05T09:05:00Z", ll2(TARGET, { live: false }));
    await h.observe("2026-12-05T09:10:00Z", ll2(TARGET, { live: false }));
    await h.observe("2026-12-05T09:15:00Z", ll2(TARGET, { live: true }));

    // The backend reports LL2's flag as it flips; the phone decides a repeat is not news (#19).
    expect(h.sent.map((c) => c.kinds)).toEqual([["stream-live"], ["stream-ended"], ["stream-live"]]);
  });

  it("sends one message about a scrubbed try, and none for the next try that its scrub creates", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    const first = (await liveLaunchForSource(db, SOURCE))!;
    await h.observe("2026-12-05T07:30:00Z", ll2("2026-12-06T10:00:00Z"));

    expect(h.sent.map((c) => c.kinds)).toEqual([["scrub"]]);
    expect(h.sent[0].launch).toMatchObject({ id: first.item.id, status: "Scrubbed", targetTime: TARGET });
    expect((await liveLaunchForSource(db, SOURCE))!.item.id).not.toBe(first.item.id);
  });

  it("sends nothing while a Launch is Time TBD or Date TBD before and after", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET, { precision: "Day" }));
    await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-06T00:00:00Z", { precision: "Day" }));
    await h.observe("2026-12-01T12:05:00Z", ll2("2026-12-07T00:00:00Z", { precision: "Month" }));

    expect(h.sent).toEqual([]);
  });

  it("sends when a Time TBD Launch gains its hour, so the phone can start its reminders", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET, { precision: "Day" }));
    await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T10:00:00Z"));

    expect(h.sent.map((c) => c.kinds)).toEqual([["target-time"]]);
  });

  it("sends nothing at all when no publisher is configured", async () => {
    const h = harness();
    await h.observe(FIRST, ll2(TARGET));
    const report = await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));

    expect(h.sent).toEqual([]);
    expect(report.push).toEqual({ detected: 1, sent: 0, failed: 0 });
  });
});

describe("a publisher that does not deliver", () => {
  it("fails no tick, and the data is stored as polled", async () => {
    const h = harness(async (changes) => ({ sent: 0, failed: changes.length }));
    await h.observe(FIRST, ll2(TARGET));
    const report = await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));

    expect(report.push).toEqual({ detected: 1, sent: 0, failed: 1 });
    expect((await liveLaunchForSource(db, SOURCE))!.item.targetTime).toBe("2026-12-05T14:00:00Z");
  });

  it("is not allowed to throw out of the tick", async () => {
    const h = harness(async () => {
      throw new Error("publisher exploded");
    });
    await h.observe(FIRST, ll2(TARGET));
    const report = await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));

    expect(report.push).toEqual({ detected: 1, sent: 0, failed: 1 });
    expect(report.error).toBeUndefined();
  });
});

describe("a tick that fails part-way", () => {
  it("still tells phones about the changes it had already stored, which would otherwise never be sent", async () => {
    let explode = false;
    const boom: Normalizer = {
      name: "boom",
      async normalizePage() {
        if (explode) throw new Error("a later step failed");
      },
    };
    const h = harness(ok, [...DEFAULT_NORMALIZERS, boom]);
    await h.observe(FIRST, ll2(TARGET));

    explode = true;
    await expect(h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"))).rejects.toThrow("a later step failed");

    expect(h.sent.map((c) => c.kinds)).toEqual([["target-time"]]);
    expect((await liveLaunchForSource(db, SOURCE))!.item.targetTime).toBe("2026-12-05T14:00:00Z");
  });
});

describe("what it costs D1", () => {
  it("adds no query to a tick: a change is found from rows the poll already read", async () => {
    const run = async (publish?: Publish) => {
      await beforeEachReset();
      const h = harness(publish);
      await h.observe(FIRST, ll2(TARGET));
      return (await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z", { status: "hold" }))).d1;
    };
    const without = await run();
    const withPush = await run(ok);

    expect(withPush).toEqual(without);
  });
});

async function beforeEachReset() {
  const tables = ["launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch([...tables.map((t) => db.prepare(`DELETE FROM ${t}`)), db.prepare("DELETE FROM sqlite_sequence")]);
}

describe("the message of a detected change", () => {
  it("is the agreed message for that Launch", async () => {
    const h = harness(ok);
    await h.observe(FIRST, ll2(TARGET));
    await h.observe("2026-12-01T12:00:00Z", ll2("2026-12-05T14:00:00Z"));

    const { message } = launchUpdateMessage(h.sent[0]) as { message: { data: Record<string, string>; condition: string } };
    expect(message.condition).toBe("'all' in topics || 'pad-80' in topics || 'agency-121' in topics");
    expect(message.data).toMatchObject({ type: "launch-update", status: "Go for Launch", targetTime: "2026-12-05T14:00:00Z", change: "target-time" });
  });
});
