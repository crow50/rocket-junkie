// Streams as the app sees them (#7): a detailed lookup of a synthetic LL2 record, read back through
// the Worker's read API. No LL2 response was captured; every fixture here is synthetic.
import { env } from "cloudflare:workers";
import { attach, listAttachments, liveLaunchForSource, recordDerivation, type DerivedInput } from "../src/domain";
import { beforeEach, describe, expect, it, vi } from "vitest";
import nasa from "./fixtures/ll2/synthetic/lookup-detailed-nasa.json";
import detailedStreams from "./fixtures/ll2/synthetic/lookup-detailed-streams.json";
import spacexWithLinks from "./fixtures/ll2/synthetic/references-spacex-detailed.json";
import xOnly from "./fixtures/ll2/synthetic/lookup-detailed-x-only.json";
import { db, fakeLl2, HOUR, launch, MIN, read, resetDb, T0, U } from "./support/fake-ll2";

vi.setConfig({ testTimeout: 30_000 });
beforeEach(resetDb);

/**
 * LL2 lists a Launch in its `normal` upcoming feed, without streams, and serves `record` by id.
 * Two ticks: the sweep stores the Launch, then it gets its detailed lookup.
 */
export async function looked(record: Record<string, unknown>, ll2 = fakeLl2()) {
  // A `normal` record carries neither list.
  const { vid_urls: _, info_urls: __, ...listed } = record;
  ll2.show({ ...listed, response_mode: "normal" });
  ll2.showById(record);
  await ll2.tickAt(T0);
  await ll2.tickAt(T0 + MIN);
  return ll2;
}

/** The first listed Launch's Streams. */
// Read from the Launch's own page: the list leaves out the Streams we matched from YouTube (#9, docs/api.md).
const streams = async (): Promise<Record<string, any>[]> => {
  const id = (await read("/launches")).launches[0].id;
  return (await read(`/launches/${id}`)).launch.streams;
};

describe("Streams from a detailed lookup", () => {
  it("are one per distinct URL, with LL2's fields as given", async () => {
    await looked(detailedStreams);
    const listed = await streams();

    expect(listed.map((s) => s.url).sort()).toEqual([
      "https://www.youtube.com/live/synthetic03",
      "https://www.youtube.com/watch?v=synthetic01",
      "https://www.youtube.com/watch?v=synthetic04",
      "https://youtu.be/synthetic02",
    ]);
    expect(listed.find((s) => s.url.endsWith("synthetic01"))).toMatchObject({
      id: expect.any(String),
      title: "Starlink Mission",
      publisher: "SpaceX",
      ll2Type: { id: "1", name: "Official Webcast" },
      language: "English",
      live: true,
      startTime: "2026-12-12T03:00:00Z",
      endTime: "2026-12-12T03:45:00Z",
      provenance: {
        class: "Asserted",
        agent: { kind: "source", name: "Launch Library 2", version: null },
        method: "vid_urls",
        retrievedAt: "2026-12-10T12:01:00.000Z",
        sourceUrl: "https://ll.thespacedevs.com/2.3.0/launches/00000000-0000-4000-8000-000000000001/",
      },
    });
  });

  it("appear the same in one Launch's detail", async () => {
    await looked(detailedStreams);
    const [listed] = (await read("/launches")).launches;
    expect((await read(`/launches/${listed.id}`)).launch.streams).toEqual(listed.streams);
  });

  it("carry no image", async () => {
    await looked(detailedStreams);
    expect(JSON.stringify(await streams())).not.toContain("synthetic-feature-image");
  });
});

/** A synthetic `vid_urls` entry. */
export const vid = (url: string, over: Record<string, unknown> = {}) => ({
  url,
  title: "Webcast",
  publisher: "SpaceX",
  priority: 5,
  type: { id: 1, name: "Official Webcast" },
  language: { id: 1, name: "English", code: "en" },
  start_time: null,
  end_time: null,
  live: false,
  ...over,
});

/**
 * A Launch 30 hours out, looked up at T0 and again 24 hours before liftoff, with the stream list
 * `first` then `second`. Returns the Streams listed after each.
 */
export async function lookedTwice(first: unknown[], second: unknown[]) {
  const record = launch(T0 + 30 * HOUR);
  const ll2 = await looked({ ...record, vid_urls: first });
  const before = await streams();
  ll2.showById({ ...record, vid_urls: second });
  await ll2.tickAt(T0 + 6 * HOUR);
  await ll2.tickAt(T0 + 6 * HOUR + MIN);
  expect(ll2.lookups).toHaveLength(2);
  return { ll2, before, after: await streams() };
}

const A = "https://www.youtube.com/watch?v=synthetic0a";
const B = "https://www.youtube.com/watch?v=synthetic0b";

describe("looking a Launch up again", () => {
  const rows = async () => {
    const out: Record<string, unknown[]> = {};
    for (const t of ["stream", "attachment", "prov_entity", "prov_activity"]) {
      out[t] = (await db.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all()).results;
    }
    return out;
  };

  it("changes nothing when the data is the same", async () => {
    const list = [vid(A), vid(B, { priority: 2 })];
    const record = launch(T0 + 30 * HOUR);
    const ll2 = await looked({ ...record, vid_urls: list });
    const before = await rows();
    await ll2.tickAt(T0 + 6 * HOUR);
    await ll2.tickAt(T0 + 6 * HOUR + MIN);
    expect(ll2.lookups).toHaveLength(2);
    // The sweep at T0 + 6h also re-records nothing for an unchanged Launch.
    expect(await rows()).toEqual(before);
  });

  it("updates a Stream's fields in place", async () => {
    const { before, after } = await lookedTwice(
      [vid(A, { title: "Scheduled", live: null })],
      [vid(A, { title: "Now with a title", priority: 9, start_time: "2026-12-10T18:00:00Z" })],
    );
    expect(after).toEqual([
      { ...before[0], title: "Now with a title", startTime: "2026-12-10T18:00:00Z" },
    ]);
  });
});

describe("how a Stream can be played", () => {
  it("is youtube for NASA's YouTube stream and open_link for plus.nasa.gov", async () => {
    await looked(nasa);
    expect((await streams()).map((s) => [s.url, s.playbackKind])).toEqual([
      ["https://www.youtube.com/watch?v=synthetic05", "youtube"],
      ["https://plus.nasa.gov/scheduled-video/synthetic-launch/", "open_link"],
    ]);
  });
});

describe("X Streams", () => {
  it("are recorded but hidden by default, with the reason, as for a Falcon 9 with only an X webcast", async () => {
    await looked(xOnly);
    expect(await streams()).toEqual([
      expect.objectContaining({
        url: "https://x.com/i/broadcasts/1synthetic",
        publisher: "X",
        hidden: true,
        hiddenReason: "Links to X (x.com, twitter.com) are hidden by default",
        playbackKind: "open_link",
      }),
    ]);
  });

  it("are the only ones hidden", async () => {
    await looked(nasa);
    for (const s of await streams()) expect(s).toMatchObject({ hidden: false, hiddenReason: null });
  });
});

describe("the order Streams are listed in", () => {
  const ids = async () => (await streams()).map((s) => s.url.slice(-11));

  it("is the ranked order, not the order LL2 lists them in", async () => {
    await looked(detailedStreams);
    expect(await ids()).toEqual(["synthetic01", "synthetic02", "synthetic03", "synthetic04"]);
  });

  it("follows the ranking settings", async () => {
    const vars = env as unknown as Record<string, string>;
    const before = vars.LL2_STREAM_TYPE_ORDER;
    vars.LL2_STREAM_TYPE_ORDER = "Unofficial Re-stream,Unofficial Webcast,Official Webcast";
    try {
      await looked(detailedStreams);
      // The Space Devs' video stays last whatever the order of types.
      expect(await ids()).toEqual(["synthetic03", "synthetic02", "synthetic01", "synthetic04"]);
    } finally {
      vars.LL2_STREAM_TYPE_ORDER = before;
    }
  });
});

describe("a Stream LL2 no longer lists", () => {
  const urls = (list: Record<string, any>[]) => list.map((s) => s.url);
  /** Every Stream URL stored for the Launch, listed or not. */
  const stored = async () => {
    const [{ id }] = (await read("/launches")).launches;
    const attached = await listAttachments(db, { type: "launch", id: Number(id) }, { includeWithdrawn: true });
    return attached.filter((a) => a.item.type === "stream").map((a) => a.item.item.url).sort();
  };

  it("is withdrawn: no longer listed, but kept", async () => {
    const { after } = await lookedTwice([vid(A), vid(B)], [vid(A)]);
    expect(urls(after)).toEqual([A]);
    expect(await stored()).toEqual([A, B]);
  });

  it("is every Stream when the list comes back empty", async () => {
    const { after } = await lookedTwice([vid(A), vid(B)], []);
    expect(after).toEqual([]);
  });

  it("and a changed URL is one withdrawn Stream plus a new one", async () => {
    const { before, after } = await lookedTwice([vid(A)], [vid(B)]);
    expect(urls(after)).toEqual([B]);
    expect(after[0].id).not.toBe(before[0].id);
    expect(await stored()).toEqual([A, B]);
  });

  it("comes back as the same Stream if LL2 lists it again", async () => {
    const { ll2, before } = await lookedTwice([vid(A), vid(B)], [vid(A)]);
    ll2.showById({ ...launch(T0 + 30 * HOUR), vid_urls: [vid(A), vid(B)] });
    await ll2.tickAt(T0 + 29 * HOUR - MIN);
    await ll2.tickAt(T0 + 29 * HOUR); // the 1-hour lookup
    expect((await streams()).map((s) => [s.id, s.url])).toEqual(before.map((s) => [s.id, s.url]));
  });

  it("never takes with it a Stream we matched ourselves", async () => {
    const record = launch(T0 + 30 * HOUR);
    const ll2 = await looked({ ...record, vid_urls: [vid(A)] });
    const held = (await liveLaunchForSource(db, U(1)))!;
    const matched: DerivedInput = {
      class: "Derived", rule: "stream-match", ruleVersion: "1", derivedFrom: [held.entityId],
      method: "channel+window+mission", retrievedAt: "2026-12-10T13:00:00.000Z",
    };
    const { id } = await recordDerivation(db, { type: "stream", url: B }, matched);
    await attach(db, { type: "launch", id: held.item.id }, { type: "stream", id }, matched);

    ll2.showById({ ...record, vid_urls: [] });
    await ll2.tickAt(T0 + 6 * HOUR);
    await ll2.tickAt(T0 + 6 * HOUR + MIN);
    expect(urls(await streams())).toEqual([B]);
  });

  it("is never one a response without the stream list, or a normal-level poll, left out", async () => {
    const record = launch(T0 + 30 * HOUR);
    const ll2 = await looked({ ...record, vid_urls: [vid(A)] });
    // A normal poll carries no stream list; even an empty one there would not count.
    ll2.show({ ...record, name: "Renamed", vid_urls: [] });
    await ll2.tickAt(T0 + 2 * HOUR);
    expect((await read("/launches")).launches[0].name).toBe("Renamed");
    expect(urls(await streams())).toEqual([A]);

    ll2.showById(record); // a detailed response that omits the list
    await ll2.tickAt(T0 + 6 * HOUR);
    await ll2.tickAt(T0 + 6 * HOUR + MIN);
    expect(ll2.lookups).toHaveLength(2);
    expect(urls(await streams())).toEqual([A]);
  });
});

describe("live", () => {
  it("is false whenever the Launch's webcast is not on, whatever LL2 last said of the Stream", async () => {
    const record = { ...launch(T0 + 30 * HOUR, { webcastLive: true }), vid_urls: [vid(A, { live: true }), vid(B)] };
    const ll2 = await looked(record);
    expect((await streams()).map((s) => s.live)).toEqual([true, false]);

    // A normal poll says the webcast is over; LL2's stream list still says A is live.
    ll2.show(launch(T0 + 30 * HOUR));
    ll2.showById({ ...record, webcast_live: false });
    await ll2.tickAt(T0 + 2 * HOUR);
    expect((await streams()).map((s) => s.live)).toEqual([false, false]);
  });

  it("puts the live Stream first among equals", async () => {
    await looked({ ...launch(T0 + 30 * HOUR, { webcastLive: true }), vid_urls: [vid(A), vid(B, { live: true })] });
    expect((await streams()).map((s) => [s.url, s.live])).toEqual([[B, true], [A, false]]);
  });
});

describe("a Scrubbed try (#6)", () => {
  const liftoff = T0 + 5 * HOUR;
  const first = { ...launch(liftoff, { webcastLive: true }), vid_urls: [vid(A, { live: true })] };
  /** LL2's record after the call-off: the next try, not yet known even to the month. */
  const calledOff = { ...launch(T0 + 500 * HOUR, { precision: "Year" }), vid_urls: [vid(B)] };
  const listedTry = async () => (await read("/launches")).launches[0];
  const summary = (list: Record<string, any>[]) => list.map((s) => [s.url, s.live]);

  it("keeps the Streams it had, none live, and is not looked up again", async () => {
    const ll2 = await looked(first);
    const { vid_urls: _, ...listed } = calledOff;
    ll2.show(listed);
    ll2.showById(calledOff);
    await ll2.tickAt(T0 + 3 * HOUR); // the poll that infers the scrub
    await ll2.tickAt(liftoff - HOUR); // when the frozen target's 1-hour lookup would have been
    await ll2.tickAt(liftoff - HOUR + MIN);

    const scrubbed = await listedTry();
    expect(scrubbed.scrub).not.toBeNull();
    expect(summary(scrubbed.streams)).toEqual([[A, false]]);
    expect(ll2.lookups).toHaveLength(1);
  });

  it("is left as it was by the lookup that itself reveals the call-off", async () => {
    const ll2 = await looked(first);
    ll2.showById(calledOff); // the feed has not caught up; the 1-hour lookup sees it first
    await ll2.tickAt(liftoff - HOUR);
    expect(ll2.lookups).toHaveLength(2);

    const scrubbed = await listedTry();
    expect(scrubbed.scrub).not.toBeNull();
    expect(summary(scrubbed.streams)).toEqual([[A, false]]);
  });

  it("passes nothing on: the next try gets its own Streams from its own lookup", async () => {
    const ll2 = await looked(first);
    const next = { ...launch(T0 + 29 * HOUR), vid_urls: [vid(B)] };
    const { vid_urls: _, ...listed } = next;
    ll2.show(listed);
    ll2.showById(next);
    await ll2.tickAt(T0 + 3 * HOUR);
    await ll2.tickAt(T0 + 3 * HOUR + MIN);

    const live = await listedTry();
    expect(summary(live.streams)).toEqual([[B, false]]);
    const old = (await read(`/launches/${live.previousLaunchId}`)).launch;
    expect(summary(old.streams)).toEqual([[A, false]]);
  });
});

describe("what LL2 sends is untrusted", () => {
  it("skips an entry without a web URL and keeps the rest", async () => {
    await looked({
      ...launch(T0 + 30 * HOUR),
      vid_urls: [vid("javascript:alert(1)"), vid("intent://scan/#Intent;end"), vid("not a url"), null, { title: "No URL" }, vid(A)],
    });
    expect((await streams()).map((s) => s.url)).toEqual([A]);
  });

  it("does not withdraw on a list in which no entry can be read", async () => {
    const { after } = await lookedTwice([vid(A)], [{ link: A, title: "A renamed field" }]);
    expect(after.map((s) => s.url)).toEqual([A]);
  });

  it("puts the higher priority first among Streams of one type, as LL2 gives priority", async () => {
    await looked({ ...launch(T0 + 30 * HOUR), vid_urls: [vid(A, { priority: 2 }), vid(B, { priority: 8 })] });
    expect((await streams()).map((s) => s.url)).toEqual([B, A]);
  });
});

describe("the lookup that fetches Streams", () => {
  it("also brings the Launch's own info_urls, which become References (#10)", async () => {
    await looked(spacexWithLinks.results[0]);
    const [listed] = (await read("/launches")).launches;
    const fromTheLaunch = listed.references.filter((r: any) => r.provenance.fields.includes("info_urls"));
    expect(fromTheLaunch.map((r: any) => r.url)).toContain("https://www.spacex.com/launches/sl-12-7");
  });
});
