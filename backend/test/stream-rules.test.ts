// The pure rules about Streams (#7): how one can be played, which are hidden, and their order.
// Every URL and record here is synthetic.
import { describe, expect, it } from "vitest";
import { DEFAULT_RANKING, hiddenReason, playbackKind, rankStreams, type Rankable, type StreamRanking } from "../src/streams";

describe("playback kind", () => {
  it.each([
    "https://www.youtube.com/watch?v=synthetic01",
    "https://youtube.com/watch?feature=share&v=synthetic01",
    "https://m.youtube.com/watch?v=synthetic01",
    "https://youtu.be/synthetic01",
    "https://youtu.be/synthetic01?t=30",
    "https://www.youtube.com/live/synthetic01",
    "https://www.youtube.com/embed/synthetic01",
    "https://www.youtube-nocookie.com/embed/synthetic01",
  ])("is youtube for %s", (url) => {
    expect(playbackKind(url)).toBe("youtube");
  });

  it.each([
    // YouTube pages with no one video to embed.
    "https://www.youtube.com/@SpaceX",
    "https://www.youtube.com/@SpaceX/live",
    "https://www.youtube.com/channel/UCsynthetic0000000000000",
    "https://www.youtube.com/c/NASA/live",
    "https://www.youtube.com/playlist?list=PLsynthetic01",
    "https://www.youtube.com/watch?list=PLsynthetic01",
    "https://www.youtube.com/embed/videoseries?list=PLsynthetic01",
    "https://www.youtube.com/embed/live_stream?channel=UCsynthetic",
    "https://youtu.be/",
    // Everything else.
    "https://plus.nasa.gov/scheduled-video/synthetic-launch/",
    "https://x.com/i/broadcasts/1synthetic",
    "https://example.org/watch?v=synthetic01",
    "https://notyoutube.com/watch?v=synthetic01",
    "https://www.youtube.com.example.org/watch?v=synthetic01",
    "not a url",
  ])("is open_link for %s", (url) => {
    expect(playbackKind(url)).toBe("open_link");
  });
});

describe("hidden by default", () => {
  it.each([
    "https://x.com/i/broadcasts/1synthetic",
    "https://www.x.com/SpaceX/status/1",
    "https://twitter.com/SpaceX/status/1",
    "https://mobile.twitter.com/SpaceX",
    "HTTPS://X.COM/i/broadcasts/1synthetic",
  ])("hides %s and records why", (url) => {
    expect(hiddenReason(url)).toBe("Links to X (x.com, twitter.com) are hidden by default");
  });

  it.each([
    "https://www.youtube.com/watch?v=synthetic01",
    "https://plus.nasa.gov/scheduled-video/synthetic-launch/",
    "https://notx.com/watch",
    "https://x.com.example.org/watch",
    "https://example.org/x.com",
    "not a url",
  ])("does not hide %s", (url) => {
    expect(hiddenReason(url)).toBeNull();
  });
});

/** A synthetic Stream to rank, named so a result can be read back. */
const stream = (name: string, over: Partial<Rankable> = {}) => ({
  name,
  typeName: "Official Webcast",
  publisher: "Publisher",
  priority: 5,
  live: false,
  startTime: null,
  ...over,
});
/** The names in ranked order, given in reverse of the expected order so a no-op cannot pass. */
const ranked = (expected: ReturnType<typeof stream>[], ranking: StreamRanking = DEFAULT_RANKING) =>
  rankStreams([...expected].reverse(), ranking).map((s) => s.name);
const names = (streams: { name: string }[]) => streams.map((s) => s.name);

const TYPES = [
  "Official Webcast",
  "Official Re-stream",
  "Unofficial Webcast",
  "Unofficial Re-stream",
  "Technical Webcast",
  "24/7 Live Feed",
  "Web Conference",
  "Video",
];

describe("ranking", () => {
  it("groups by LL2 type in the set order, whatever the priority", () => {
    const expected = TYPES.map((typeName, i) => stream(typeName, { typeName, priority: i }));
    expect(ranked(expected)).toEqual(names(expected));
  });

  it("breaks a tie within a type by LL2's priority, higher first by default", () => {
    const expected = [stream("ten", { priority: 10 }), stream("four", { priority: 4 }), stream("none", { priority: null })];
    expect(ranked(expected)).toEqual(["ten", "four", "none"]);
  });

  it("puts lower priority first when the setting says so, and no priority still last", () => {
    const expected = [stream("four", { priority: 4 }), stream("ten", { priority: 10 }), stream("none", { priority: null })];
    expect(ranked(expected, { ...DEFAULT_RANKING, higherPriorityFirst: false })).toEqual(["four", "ten", "none"]);
  });

  it("breaks remaining ties live first, then by earlier start time, unknown start last", () => {
    const expected = [
      stream("live", { live: true, startTime: "2026-12-12T03:00:00Z" }),
      stream("earlier", { startTime: "2026-12-12T01:00:00Z" }),
      // The same moment written with an offset still sorts by the moment.
      stream("later", { startTime: "2026-12-12T00:00:00-02:00" }),
      stream("unknown"),
    ];
    expect(ranked(expected)).toEqual(["live", "earlier", "later", "unknown"]);
  });

  it("sorts a Recap and The Space Devs' summary video last, even one typed Unofficial Re-stream", () => {
    const expected = [
      stream("video", { typeName: "Video", priority: 1 }),
      stream("space devs", { typeName: "Unofficial Re-stream", publisher: "The Space Devs", priority: 10 }),
      stream("recap", { typeName: "Recap", priority: 9 }),
    ];
    expect(ranked(expected)).toEqual(["video", "space devs", "recap"]);
  });

  it("matches a sort-last publisher exactly, not one that merely contains it", () => {
    const expected = [
      stream("contains", { typeName: "Unofficial Re-stream", publisher: "Friends of The Space Devs" }),
      stream("case", { typeName: "Video", publisher: "the space devs" }),
      stream("exact", { publisher: "The Space Devs" }),
    ];
    expect(ranked(expected)).toEqual(["contains", "case", "exact"]);
  });

  it("puts an unseen or missing type after the known types and before the last group", () => {
    const expected = [
      stream("video", { typeName: "Video", priority: 1 }),
      stream("unseen", { typeName: "Hologram", priority: 10 }),
      stream("untyped", { typeName: null, priority: 2 }),
      stream("recap", { typeName: "Recap", priority: 11 }),
    ];
    expect(ranked(expected)).toEqual(["video", "unseen", "untyped", "recap"]);
  });
});
