// The pure rules about Streams (#7): how one can be played, which are hidden, and their order.
// Every URL and record here is synthetic.
import { describe, expect, it } from "vitest";
import { hiddenReason, playbackKind } from "../src/streams";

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
