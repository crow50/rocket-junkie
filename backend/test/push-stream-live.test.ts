// The "stream live" push waits for the Streams (#19). LL2 turns a Launch's `webcast_live` on in an ordinary
// poll, but the Streams only arrive with the detailed lookup that follows. On 2026-12-21 the push went out
// with that poll, the phone read the Launch while it still held the previous try's Streams (none live),
// found nothing to announce and dropped it, and no second push ever came. These tests run ticks through a
// fake LL2 and a fake publisher; every launch and stream is SYNTHETIC (see support/fake-ll2).
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { TickReport } from "../src/ll2/poller";
import { observeLaunch, type StreamLookupState } from "../src/ll2/stream-lookups";
import type { PushChange } from "../src/push/message";
import { db, fakeLl2, HOUR, launch, MIN, read, resetDb, T0 } from "./support/fake-ll2";

vi.setConfig({ testTimeout: 60_000 });
beforeEach(resetDb);

// Far enough out that no milestone lookup falls inside the first hours.
const liftoff = T0 + 48 * HOUR;
const live = [{ url: "https://www.youtube.com/watch?v=aaaaaaaaaaa", live: true }];
const notLive = [{ url: "https://www.youtube.com/watch?v=aaaaaaaaaaa", live: false }];

interface Sent {
  at: number;
  kinds: string[];
  /** The Streams the read API held for the Launch at the moment the push was sent. */
  liveStreamsThen: number;
}

/** A fake LL2 whose pushes are recorded together with what the read API said when each was sent. */
function setup() {
  const ll2 = fakeLl2();
  const sent: Sent[] = [];
  ll2.publishTo(async (changes: PushChange[]) => {
    const [{ launches }] = [await read("/launches")];
    for (const c of changes) {
      const row = launches.find((l: { id: string }) => l.id === String(c.launch.id));
      sent.push({ at: ll2.now, kinds: c.kinds, liveStreamsThen: row ? row.streams.filter((s: { live: boolean }) => s.live).length : 0 });
    }
    return { sent: changes.length, failed: 0 };
  });
  /** One tick a minute until `until`, keeping every report. */
  const step = async (until: number) => {
    const reports: Array<[number, TickReport]> = [];
    while (ll2.now < until) reports.push([ll2.now + MIN, await ll2.tickAt(ll2.now + MIN)]);
    return reports;
  };
  return { ll2, sent, step };
}

/** A Launch first seen and given its first lookup, with no webcast yet. */
async function looked() {
  const s = setup();
  s.ll2.show(launch(liftoff, { streams: notLive }));
  await s.ll2.tickAt(T0);
  await s.step(T0 + 5 * MIN);
  expect(s.ll2.lookups).toHaveLength(1);
  expect(s.sent).toEqual([]);
  return s;
}

describe("the push for a webcast going live", () => {
  it("is sent after the lookup that stores a live Stream, never by the poll that sees the flag turn on", async () => {
    const { ll2, sent, step } = await looked();

    ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    const reports = await step(T0 + 3 * HOUR);

    expect(sent).toHaveLength(1);
    expect(sent[0].kinds).toEqual(["stream-live"]);
    // What the phone reads when the push arrives already has a live Stream in it.
    expect(sent[0].liveStreamsThen).toBe(1);
    // It went out in the tick that made the lookup, which came after the poll that saw the flag.
    const flagSeen = reports.find(([, r]) => r.incremental === "ok" && r.counts.updated > 0)![0];
    const lookupAt = ll2.lookups[1].at;
    expect(lookupAt).toBeGreaterThan(flagSeen);
    expect(sent[0].at).toBe(lookupAt);
    expect(reports.filter(([at]) => at < lookupAt).every(([, r]) => r.push.sent === 0)).toBe(true);
  });

  it("says in the tick's report and count that the message was about a stream going live", async () => {
    const { ll2, step } = await looked();
    ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    const reports = await step(T0 + 3 * HOUR);

    const pushed = reports.map(([, r]) => r.push).filter((p) => p.detected > 0);
    expect(pushed).toEqual([{ detected: 1, sent: 1, failed: 0, kinds: { "stream-live": { sent: 1, failed: 0 } } }]);
  });

  it("is sent once: later polls and lookups that still show it live send nothing more", async () => {
    const { ll2, sent, step } = await looked();
    ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    await step(T0 + 6 * HOUR);

    expect(sent).toHaveLength(1);
    expect(await db.prepare("SELECT live_push_owed FROM stream_lookup").first()).toEqual({ live_push_owed: 0 });
  });

  it("is sent in the same tick when the lookup is the first to show the webcast on", async () => {
    const { ll2, sent, step } = await looked();
    // The feed has not caught up; the detailed lookup by id has.
    ll2.answerLookups(() =>
      Response.json({ ...launch(liftoff, { webcastLive: true, streams: live }), response_mode: "detailed" }),
    );
    ll2.show(launch(liftoff, { streams: notLive }));
    await ll2.tickAt(liftoff - 24 * HOUR - 5 * MIN);
    await step(liftoff - 24 * HOUR + 30 * MIN); // the 24-hour lookup

    expect(sent.map((s) => [s.kinds, s.liveStreamsThen])).toEqual([[["stream-live"], 1]]);
  });

  it("waits while LL2 lists no live Stream yet, and goes out with the lookup that shows one", async () => {
    const { ll2, sent, step } = await looked();
    ll2.show(launch(liftoff, { webcastLive: true, streams: notLive }));
    await step(T0 + 2 * HOUR);
    // The flag is on and its lookup is done, but nothing is live to announce: nothing sent, still owed.
    expect(sent).toEqual([]);
    expect(await db.prepare("SELECT live_push_owed FROM stream_lookup").first()).toEqual({ live_push_owed: 1 });

    ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    await ll2.tickAt(liftoff - 24 * HOUR - 5 * MIN);
    await step(liftoff - 24 * HOUR + 30 * MIN); // the next detailed lookup

    expect(sent.map((s) => [s.kinds, s.liveStreamsThen])).toEqual([[["stream-live"], 1]]);
  });

  it("is dropped, not kept for later, when the webcast ends before any live Stream was stored", async () => {
    const { ll2, sent, step } = await looked();
    ll2.show(launch(liftoff, { webcastLive: true, streams: notLive }));
    await step(T0 + 2 * HOUR);
    ll2.show(launch(liftoff, { streams: notLive }));
    await step(T0 + 4 * HOUR);

    expect(await db.prepare("SELECT live_push_owed FROM stream_lookup").first()).toEqual({ live_push_owed: 0 });
    // The end is still reported, as before; the phone ignores one for a Stream it never announced.
    expect(sent.map((s) => s.kinds)).toEqual([["stream-ended"]]);

    // A later go-live is owed afresh.
    ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    await step(T0 + 7 * HOUR);
    expect(sent.map((s) => s.kinds)).toEqual([["stream-ended"], ["stream-live"]]);
  });

  it("is not sent for a Launch first seen with its webcast already on", async () => {
    const s = setup();
    s.ll2.show(launch(liftoff, { webcastLive: true, streams: live }));
    await s.ll2.tickAt(T0);
    await s.step(T0 + 3 * HOUR);

    expect(s.sent).toEqual([]);
    expect(await db.prepare("SELECT live_push_owed FROM stream_lookup").first()).toEqual({ live_push_owed: 0 });
  });
});

describe("what a move of the Target time still sends at once", () => {
  it("is not held back by a webcast turning on in the same poll", async () => {
    const { ll2, sent, step } = await looked();
    // The time moves and the webcast turns on together: the move goes now, the stream-live message later.
    ll2.show(launch(liftoff + HOUR, { webcastLive: true, streams: live }));
    await step(T0 + 3 * HOUR);

    expect(sent.map((s) => s.kinds)).toEqual([["target-time"], ["stream-live"]]);
    expect(sent[0].at).toBeLessThan(sent[1].at);
    expect(sent[1].liveStreamsThen).toBe(1);
  });
});

describe("when the poller owes the push", () => {
  const seen = (webcastLive: number | null) => ({ targetTime: null, targetTimePrecision: null, statusSourceId: null, webcastLive });
  const state = (over: Partial<StreamLookupState> = {}): StreamLookupState => ({
    targetTime: null, targetSince: null, firstDone: true, done: [], webcastLive: false, ended: false, eventPending: false, livePushOwed: false, ...over,
  });

  it("from the poll that sees the webcast turn on, and not for a Launch first seen live", () => {
    expect(observeLaunch(state(), seen(1), "t").livePushOwed).toBe(true);
    expect(observeLaunch(undefined, seen(1), "t").livePushOwed).toBe(false);
  });

  it("until it is sent or the webcast turns off, and not on a poll that does not state the flag", () => {
    const owed = state({ webcastLive: true, livePushOwed: true });
    expect(observeLaunch(owed, seen(1), "t")).toBe(owed);
    expect(observeLaunch(owed, seen(null), "t").livePushOwed).toBe(true);
    expect(observeLaunch(owed, seen(0), "t").livePushOwed).toBe(false);
  });
});
