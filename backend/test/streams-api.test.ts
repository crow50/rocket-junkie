// Streams as the app sees them (#7): a detailed lookup of a synthetic LL2 record, read back through
// the Worker's read API. No LL2 response was captured; every fixture here is synthetic.
import { beforeEach, describe, expect, it } from "vitest";
import detailedStreams from "./fixtures/ll2/synthetic/lookup-detailed-streams.json";
import { fakeLl2, MIN, read, resetDb, T0 } from "./support/fake-ll2";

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
