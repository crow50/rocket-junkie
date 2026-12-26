import { describe, expect, it } from "vitest";
import { decide, nameForms, normalize, statedLiftoffNear, statedTimes, type LaunchCandidate, type VideoFacts } from "../src/youtube/match";
import { parseFeed } from "../src/youtube/feed";
import { parseChannels } from "../src/youtube/settings";
import { failureOf, readVideos } from "../src/youtube/videos";
import feedSfn from "./fixtures/youtube/feed-spaceflight-now.xml?raw";
import feedNsf from "./fixtures/youtube/feed-nasaspaceflight.xml?raw";

// The rule that attaches a third-party YouTube broadcast to a Launch (#9), alone. The feeds are REAL (test/fixtures/youtube/README.md); the
// Launches are the real captured ones of 2026-12-19, and every video's check (`videos.list`) is SYNTHETIC and labelled.

const SFN = "UCoLdERT4-TJ82PJOHSrsZLQ";
const NSF = "UCSUu1lih2RifWkKtDOJdsBA";
const CHANNELS = parseChannels(`${SFN}:Spaceflight Now,${NSF}:NASASpaceflight`);
const RULE = { windowBeforeHours: 8, windowAfterHours: 1, liftoffToleranceMinutes: 10 };

const amazon: LaunchCandidate = { id: 1, entityId: 11, missionName: "Amazon Leo (LF-04)", targetTime: "2026-12-19T11:18:00Z" };
const metop: LaunchCandidate = { id: 2, entityId: 12, missionName: "Metop-SG B1", targetTime: "2026-12-22T00:36:00Z" };
const starlink: LaunchCandidate = { id: 3, entityId: 13, missionName: "Starlink Group 15-21", targetTime: "2026-12-20T20:45:00Z" };
const starship: LaunchCandidate = { id: 4, entityId: 14, missionName: "Starlink Group 31-3 (Starship Flight 16)", targetTime: "2026-12-20T21:00:00Z" };

/** A real feed entry's title and description (XML entities undone), found by its video id. */
function entryText(xml: string, videoId: string): { title: string; description: string } {
  const entry = xml.split("<entry>").find((e) => e.includes(`<yt:videoId>${videoId}</yt:videoId>`))!;
  const unescape = (t: string) => t.replace(/&quot;/g, '"').replace(/&apos;|&#39;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
  return { title: unescape(/<title>([\s\S]*?)<\/title>/.exec(entry)![1]), description: unescape(/<media:description>([\s\S]*?)<\/media:description>/.exec(entry)![1]) };
}

const video = (over: Partial<VideoFacts>): VideoFacts => ({
  videoId: "aaaaaaaaaaa", channelId: SFN, title: "SYNTHETIC title", description: "SYNTHETIC description", scheduledStart: null, actualStart: null, ...over,
});

describe("the feeds", () => {
  it("reads the real feeds: 15 entries each, with the video, the channel and the update time", () => {
    const sfn = parseFeed(feedSfn, SFN);
    const nsf = parseFeed(feedNsf, NSF);
    expect(sfn).toHaveLength(15);
    expect(nsf).toHaveLength(15);
    expect(sfn.find((e) => e.videoId === "DS0Njsyy3ts")).toMatchObject({ channelId: SFN });
    expect(sfn.every((e) => /^[A-Za-z0-9_-]{11}$/.test(e.videoId) && e.updated.endsWith("Z"))).toBe(true);
  });

  it("keeps only entries of the channel the feed is for, and nothing from text that is not a feed", () => {
    expect(parseFeed(feedSfn, NSF)).toEqual([]);
    expect(parseFeed("<html>not a feed</html>", SFN)).toEqual([]);
  });
});

describe("the allowlist setting", () => {
  it("reads channel id and name pairs, and leaves out an entry that is neither", () => {
    expect(parseChannels(`${SFN}:Spaceflight Now, nonsense ,UCtooShort:X,${NSF}:`)).toEqual([{ id: SFN, name: "Spaceflight Now" }]);
  });
});

describe("normalising and the forms of a name", () => {
  it("ignores case, spaces, hyphens and punctuation: Metop-SG B1 is Metop-SGB1", () => {
    expect(normalize("Metop-SG B1")).toBe(normalize("Eumetsat's Metop-SGB1").slice(-9));
    expect(normalize("Metop-SG B1")).toBe("metopsgb1");
  });

  it("tries a mission name in full, without a trailing parenthesis, and as the text inside it", () => {
    expect(nameForms("Amazon Leo (LF-04)").map((f) => [f.form, f.text])).toEqual([
      ["mission-name", "Amazon Leo (LF-04)"],
      ["mission-name-without-parenthesis", "Amazon Leo"],
      ["mission-name-parenthesis-text", "LF-04"],
    ]);
    expect(nameForms("Starlink Group 31-3 (Starship Flight 16)").map((f) => f.text)).toEqual(["Starlink Group 31-3 (Starship Flight 16)", "Starlink Group 31-3", "Starship Flight 16"]);
  });

  it("does not use a name too short to stand for one thing", () => {
    expect(nameForms("Test (A1)").map((f) => f.text)).toEqual(["Test (A1)", "Test"]);
    expect(nameForms("A1")).toEqual([]);
  });
});

describe("liftoff times stated in a description", () => {
  it("reads (1118 UTC) and 11:18 UTC, and not an hour or minute that cannot be", () => {
    expect(statedTimes("scheduled for 6:18 a.m. EST (1118 UTC).")).toEqual([{ hour: 11, minute: 18 }]);
    expect(statedTimes("at 11:18 UTC and 0036 UTC")).toEqual([{ hour: 11, minute: 18 }, { hour: 0, minute: 36 }]);
    expect(statedTimes("2599 UTC, 1260 UTC, UTC")).toEqual([]);
  });

  it("is within 10 minutes of the Target time, on its day or the day either side of it", () => {
    const t = Date.parse("2026-12-19T11:18:00Z");
    const near = (text: string) => statedLiftoffNear(text, t, 10 * 60_000);
    expect(near("(1118 UTC)")).toBe(t);
    expect(near("(1128 UTC)")).toBe(t + 10 * 60_000);
    expect(near("(1129 UTC)")).toBeNull();
    // A liftoff just after midnight UTC, stated against a Target time just before it.
    expect(statedLiftoffNear("0004 UTC", Date.parse("2026-12-22T23:58:00Z"), 10 * 60_000)).toBe(Date.parse("2026-12-23T00:04:00Z"));
  });
});

describe("the rule", () => {
  it("matches a title with the mission name's parenthesis removed (the real Amazon Leo broadcast)", () => {
    // SYNTHETIC check: the real feed entry's title and description, a start time of 07:57Z (3 h 21 min before liftoff, as the research found).
    const { title } = entryText(feedSfn, "DS0Njsyy3ts");
    expect(title).toBe("Live: SpaceX Falcon 9 rocket launches from Cape Canaveral with Amazon Leo satellites");
    const verdict = decide(video({ videoId: "DS0Njsyy3ts", title, scheduledStart: "2026-12-19T07:57:00Z" }), CHANNELS, [amazon, metop], RULE);
    expect(verdict).toMatchObject({
      kind: "match",
      launch: { id: 1 },
      inputs: {
        channelId: SFN,
        channelName: "Spaceflight Now",
        videoId: "DS0Njsyy3ts",
        startTime: "2026-12-19T07:57:00.000Z",
        windowStart: "2026-12-19T03:18:00.000Z",
        windowEnd: "2026-12-19T12:18:00.000Z",
        signal: "mission-name-in-title",
        nameForm: "mission-name-without-parenthesis",
        name: "Amazon Leo",
        statedLiftoff: null,
      },
    });
  });

  it("matches on the description when the title omits the mission (the Metop-SG B1 case)", () => {
    // SYNTHETIC, after the research's description of the real broadcast: the title has no mission, the description has Eumetsat's spelling.
    const verdict = decide(
      video({
        title: "Ariane 6 rocket launches European weather satellite",
        description: "Liftoff from the Guiana Space Centre carrying Eumetsat's Metop-SGB1 weather satellite.",
        scheduledStart: "2026-12-21T21:00:00Z",
      }),
      CHANNELS,
      [amazon, metop],
      RULE,
    );
    expect(verdict).toMatchObject({ kind: "match", launch: { id: 2 }, inputs: { signal: "mission-name-in-description", nameForm: "mission-name", name: "Metop-SG B1" } });
  });

  it("matches on a liftoff time in the description when no name is there (the real Amazon Leo description's time)", () => {
    const { description } = entryText(feedSfn, "DS0Njsyy3ts");
    expect(description).toContain("(1118 UTC)");
    const verdict = decide(video({ title: "SYNTHETIC title with no mission", description, scheduledStart: "2026-12-19T07:57:00Z" }), CHANNELS, [amazon], RULE);
    // The real description names "Amazon's Leo constellation", not the mission "Amazon Leo", so only the time matches.
    expect(verdict).toMatchObject({ kind: "match", inputs: { signal: "liftoff-time-in-description", nameForm: null, name: null, statedLiftoff: "2026-12-19T11:18:00.000Z" } });
  });

  it("uses the actual start once live, never the feed's published time", () => {
    const base = { title: "Amazon Leo launch", scheduledStart: "2026-12-19T01:00:00Z" };
    // The scheduled start is more than 8 hours before: outside. The actual start, once live, is inside.
    expect(decide(video(base), CHANNELS, [amazon], RULE)).toMatchObject({ kind: "none", reason: "outside-window" });
    expect(decide(video({ ...base, actualStart: "2026-12-19T08:30:00Z" }), CHANNELS, [amazon], RULE)).toMatchObject({ kind: "match" });
    expect(decide(video({ title: "Amazon Leo launch" }), CHANNELS, [amazon], RULE)).toEqual({ kind: "none", reason: "no-start" });
  });

  it("does not match a near miss: a start just outside the window, either side", () => {
    const title = "Amazon Leo launch";
    expect(decide(video({ title, scheduledStart: "2026-12-19T03:17:59Z" }), CHANNELS, [amazon], RULE)).toMatchObject({ reason: "outside-window" });
    expect(decide(video({ title, scheduledStart: "2026-12-19T03:18:00Z" }), CHANNELS, [amazon], RULE)).toMatchObject({ kind: "match" });
    expect(decide(video({ title, scheduledStart: "2026-12-19T12:18:00Z" }), CHANNELS, [amazon], RULE)).toMatchObject({ kind: "match" });
    expect(decide(video({ title, scheduledStart: "2026-12-19T12:18:01Z" }), CHANNELS, [amazon], RULE)).toMatchObject({ reason: "outside-window" });
  });

  it("does not match a video from a channel that is not on the allowlist", () => {
    const other = "UCxxxxxxxxxxxxxxxxxxxxxx";
    expect(decide(video({ channelId: other, title: "Amazon Leo launch", scheduledStart: "2026-12-19T07:57:00Z" }), CHANNELS, [amazon], RULE)).toEqual({ kind: "none", reason: "channel-not-allowed" });
  });

  it("never matches on the pad name alone", () => {
    const description = "Liftoff from Space Launch Complex 40 at Cape Canaveral Space Force Station.";
    expect(decide(video({ title: "A launch from Cape Canaveral", description, scheduledStart: "2026-12-19T07:57:00Z" }), CHANNELS, [amazon], RULE)).toEqual({ kind: "none", reason: "no-name-signal" });
  });

  it("matches neither Launch when a video fits two", () => {
    // SYNTHETIC: two launches 15 minutes apart, and a video that names both.
    const both = video({ title: "Starlink Group 15-21 and Starship Flight 16", scheduledStart: "2026-12-20T18:00:00Z" });
    expect(decide(both, CHANNELS, [starlink, starship], RULE)).toEqual({ kind: "ambiguous", launchIds: [3, 4] });
    // One name settles it.
    expect(decide(video({ title: "Starship Flight 16", scheduledStart: "2026-12-20T18:00:00Z" }), CHANNELS, [starlink, starship], RULE)).toMatchObject({ kind: "match", launch: { id: 4 } });
  });

  it("does not match a name that only appears as part of another word's digits or text it does not equal", () => {
    expect(decide(video({ title: "Starlink Group 15-2 launch", scheduledStart: "2026-12-20T18:00:00Z" }), CHANNELS, [starlink], RULE)).toMatchObject({ kind: "none" });
  });
});

describe("the check's answers", () => {
  it("reads a videos.list response's videos with their times and live state", () => {
    // SYNTHETIC, in the shape of the API reference.
    const body = {
      items: [
        { id: "aaaaaaaaaaa", snippet: { channelId: SFN, title: "T", description: "D", liveBroadcastContent: "upcoming" }, liveStreamingDetails: { scheduledStartTime: "2026-12-19T07:57:00Z" } },
        { id: "bbbbbbbbbbb", snippet: { channelId: NSF, title: "T2", description: "D2", liveBroadcastContent: "none" }, liveStreamingDetails: { actualStartTime: "2026-12-19T07:58:00Z", actualEndTime: "2026-12-19T12:00:00Z" } },
        { id: "no-channel" },
      ],
    };
    expect(readVideos(body)).toEqual([
      { id: "aaaaaaaaaaa", channelId: SFN, title: "T", description: "D", liveState: "upcoming", scheduledStart: "2026-12-19T07:57:00.000Z", actualStart: null, actualEnd: null },
      { id: "bbbbbbbbbbb", channelId: NSF, title: "T2", description: "D2", liveState: "none", scheduledStart: null, actualStart: "2026-12-19T07:58:00.000Z", actualEnd: "2026-12-19T12:00:00.000Z" },
    ]);
    expect(() => readVideos({ nope: 1 })).toThrow();
  });

  it("names a failure by what stops the checks: quota, forbidden, a rate limit, a 5xx or a refusal", () => {
    expect(failureOf(403, "quotaExceeded")).toBe("quota");
    expect(failureOf(403, "forbidden")).toBe("forbidden");
    expect(failureOf(403, null)).toBe("forbidden");
    expect(failureOf(429, null)).toBe("rate-limited");
    expect(failureOf(503, null)).toBe("server");
    expect(failureOf(400, "badRequest")).toBe("rejected");
  });
});
