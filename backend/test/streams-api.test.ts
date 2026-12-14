// Streams as the app sees them (#7): a detailed lookup of a synthetic LL2 record, read back through
// the Worker's read API. No LL2 response was captured; every fixture here is synthetic.
import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it, vi } from "vitest";
import nasa from "./fixtures/ll2/synthetic/lookup-detailed-nasa.json";
import detailedStreams from "./fixtures/ll2/synthetic/lookup-detailed-streams.json";
import xOnly from "./fixtures/ll2/synthetic/lookup-detailed-x-only.json";
import { db, fakeLl2, HOUR, launch, MIN, read, resetDb, T0 } from "./support/fake-ll2";

vi.setConfig({ testTimeout: 30_000 });
beforeEach(resetDb);

/**
 * LL2 lists a Launch in its `normal` upcoming feed, without streams, and serves `record` by id.
 * Two ticks: the sweep stores the Launch, then it gets its detailed lookup.
 */
export async function looked(record: Record<string, unknown>, ll2 = fakeLl2()) {
  const { vid_urls: _, ...listed } = record;
  ll2.show(listed);
  ll2.showById(record);
  await ll2.tickAt(T0);
  await ll2.tickAt(T0 + MIN);
  return ll2;
}

/** The first listed Launch's Streams. */
const streams = async (): Promise<Record<string, any>[]> => (await read("/launches")).launches[0].streams;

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
