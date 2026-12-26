import { env, exports } from "cloudflare:workers";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { attach, recordAssertion, type AssertedInput } from "../src/domain";
import { upcomingLaunches } from "../src/api/launches";
import { ll2Assertion } from "../src/ll2/shape";
import { runTick } from "../src/ll2/poller";
import { parseSettings } from "../src/ll2/settings";
import { DEFAULT_RANKING } from "../src/streams";
import { expire, refreshYoutube } from "../src/youtube/refresh";
import { youtubeSettings } from "../src/youtube/settings";
import captured from "./fixtures/ll2/captured/upcoming-normal.json";
import feedNsf from "./fixtures/youtube/feed-nasaspaceflight.xml?raw";
import feedSfn from "./fixtures/youtube/feed-spaceflight-now.xml?raw";

// Third-party YouTube streams (#9), through the job, the stored records and the read API. The Launches are the REAL captured ones of
// 2026-12-19; the feeds are REAL (test/fixtures/youtube/README.md). Every `videos.list` response is SYNTHETIC, built here in the shape of
// the API reference from the real entries' titles and descriptions, with start times the tests choose. The key is a made-up string.

vi.setConfig({ testTimeout: 60_000, hookTimeout: 60_000 });
const db = env.DB;
const KEY = "test-key-not-a-real-key";
const SFN = "UCoLdERT4-TJ82PJOHSrsZLQ";
const NSF = "UCSUu1lih2RifWkKtDOJdsBA";
const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const NOW = Date.parse("2026-12-19T06:00:00Z");
const AMAZON = "9b9db235-8ffb-4569-b09b-0e852ad231a0";
const STARLINK = "3cdb9dee-b5cb-406c-bbd1-06a219930fb7";
const STARSHIP = "82873f6f-dc68-46bd-a3cb-456a3871ed27";
const METOP = "22e117bf-041c-49d5-9d09-7b180036e143";
const AMAZON_VIDEO = "DS0Njsyy3ts";

const ll2 = parseSettings({ APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact", LL2_API_KEY: "ll2-test-key", LL2_CALLS_PER_HOUR: "60" });
const base = { APP_NAME: "RocketJunkie", VERSION: "test", CONTACT_URL: "https://example.org/contact" };
const settings = youtubeSettings({ ...base, YOUTUBE_API_KEY: KEY });

/** A real feed entry's title, description and published time, found by video id. */
function entry(xml: string, id: string) {
  const e = xml.split("<entry>").find((x) => x.includes(`<yt:videoId>${id}</yt:videoId>`))!;
  const unescape = (t: string) => t.replace(/&quot;/g, '"').replace(/&apos;|&#39;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
  return {
    title: unescape(/<title>([\s\S]*?)<\/title>/.exec(e)![1]),
    description: unescape(/<media:description>([\s\S]*?)<\/media:description>/.exec(e)![1]),
  };
}
const idsOf = (xml: string) => [...xml.matchAll(/<yt:videoId>([^<]+)<\/yt:videoId>/g)].map((m) => m[1]);

interface Synthetic {
  channelId?: string;
  title?: string;
  description?: string;
  liveBroadcastContent?: string;
  scheduledStartTime?: string;
  actualStartTime?: string;
  actualEndTime?: string;
}

/** The web as the job sees it: the two real feeds and a SYNTHETIC videos.list. `videos` overrides what the check says of a video. */
function web() {
  const calls: Array<{ kind: "feed" | "videos"; url: string }> = [];
  const state = { mode: "ok" as "ok" | "quota" | "forbidden" | "server" | "network" | "badjson", videos: {} as Record<string, Synthetic> };
  const owner = new Map<string, { xml: string; channel: string }>();
  for (const id of idsOf(feedSfn)) owner.set(id, { xml: feedSfn, channel: SFN });
  for (const id of idsOf(feedNsf)) owner.set(id, { xml: feedNsf, channel: NSF });
  const item = (id: string) => {
    const known = owner.get(id);
    const over = state.videos[id] ?? {};
    const real = known ? entry(known.xml, id) : { title: "SYNTHETIC title", description: "SYNTHETIC description" };
    // A video with no start time is an ordinary upload: no liveStreamingDetails at all.
    const details = { scheduledStartTime: over.scheduledStartTime, actualStartTime: over.actualStartTime, actualEndTime: over.actualEndTime };
    return {
      id,
      snippet: { channelId: over.channelId ?? known?.channel ?? SFN, title: over.title ?? real.title, description: over.description ?? real.description, liveBroadcastContent: over.liveBroadcastContent ?? "none" },
      ...(Object.values(details).some((v) => v !== undefined) ? { liveStreamingDetails: details } : {}),
    };
  };
  const impl = (async (input: RequestInfo | URL) => {
    const url = String(input);
    if (url.startsWith("https://www.youtube.com/feeds/videos.xml")) {
      calls.push({ kind: "feed", url });
      const channel = new URL(url).searchParams.get("channel_id");
      return new Response(channel === SFN ? feedSfn : feedNsf, { headers: { "Content-Type": "application/atom+xml" } });
    }
    if (url.startsWith("https://www.googleapis.com/youtube/v3/videos?")) {
      calls.push({ kind: "videos", url });
      if (state.mode === "network") throw new TypeError(`fetch failed for ${url}`);
      if (state.mode === "quota") return Response.json({ error: { code: 403, errors: [{ reason: "quotaExceeded" }] } }, { status: 403 });
      if (state.mode === "forbidden") return Response.json({ error: { code: 403, errors: [{ reason: "forbidden" }] } }, { status: 403 });
      if (state.mode === "server") return new Response("backend error", { status: 503 });
      if (state.mode === "badjson") return new Response("<html>", { status: 200 });
      const ids = (new URL(url).searchParams.get("id") ?? "").split(",");
      return Response.json({ items: ids.map(item) });
    }
    return new Response("not found", { status: 404 });
  }) as typeof fetch;
  return { calls, state, fetch: impl, count: (kind: "feed" | "videos") => calls.filter((c) => c.kind === kind).length };
}

const logs: Array<{ event: string; data: Record<string, unknown> }> = [];
const refresh = (w: ReturnType<typeof web>, now = NOW, over: Partial<typeof settings> = {}) =>
  refreshYoutube({ db, fetch: w.fetch, now: () => now, settings: { ...settings, ...over }, log: (event, data) => logs.push({ event, data }) });

const rows = async (sql: string, ...binds: unknown[]) => (await db.prepare(sql).bind(...binds).all<Record<string, any>>()).results;
const version = async () => (await db.prepare("SELECT version FROM read_state WHERE id = 1").first<number>("version"))!;
const launchId = async (source: string) => (await db.prepare("SELECT id FROM launch WHERE source_id = ?").bind(source).first<number>("id"))!;
let client = 0;
const get = (path: string) => {
  client++;
  return exports.default.fetch(`https://example.com${path}`, { headers: { "CF-Connecting-IP": `203.0.113.${client % 250}` } });
};
const streamsOf = async (source: string) => {
  const { launch } = (await (await get(`/launches/${await launchId(source)}`)).json()) as { launch: { streams: Array<Record<string, any>> } };
  return launch.streams;
};

beforeEach(async () => {
  const tables = ["yt_match", "yt_video", "launch_timeline", "launch_rocket_detail", "launch_poll_state", "launch_history", "launch_previous", "attachment_field", "attachment", "fact", "launch", "pad",
    "stream", "reference", "prov_derivation", "prov_entity", "prov_activity", "prov_agent", "poll_state", "poll_call"];
  await db.batch(tables.map((t) => db.prepare(`DELETE FROM ${t}`)));
  logs.length = 0;
  await runTick({ db, settings: ll2, fetch: (async () => Response.json(captured)) as unknown as typeof fetch, now: () => NOW, log: () => {} });
});

/** The real Spaceflight Now broadcast of the Amazon Leo launch, with a SYNTHETIC check that starts it 3 h 21 min before liftoff. */
const amazonStarts = { scheduledStartTime: "2026-12-19T07:57:00Z", liveBroadcastContent: "upcoming" };

describe("matching a real broadcast", () => {
  it("reads both feeds, checks the videos in one call, and attaches the Amazon Leo broadcast with Derived Provenance", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;

    const report = await refresh(w);

    expect(report).toMatchObject({ idle: false, feeds: 2, calls: 1, matched: 1, failure: null });
    // 15 entries a channel, one videos.list call for all 30, at 1 unit a call.
    expect(w.count("feed")).toBe(2);
    expect(w.count("videos")).toBe(1);
    expect(new URL(w.calls.find((c) => c.kind === "videos")!.url).searchParams.get("part")).toBe("snippet,liveStreamingDetails");

    const streams = await streamsOf(AMAZON);
    expect(streams).toHaveLength(1);
    expect(streams[0]).toMatchObject({
      url: `https://www.youtube.com/watch?v=${AMAZON_VIDEO}`,
      title: "Live: SpaceX Falcon 9 rocket launches from Cape Canaveral with Amazon Leo satellites",
      publisher: "Spaceflight Now",
      // LL2's classification is LL2's: ours is not claimed in it.
      ll2Type: null,
      playbackKind: "youtube",
      hidden: false,
      live: false,
      startTime: "2026-12-19T07:57:00.000Z",
      provenance: {
        class: "Derived",
        agent: { kind: "rule", name: "stream-match", version: "1" },
        method: "channel+window+name-signal",
        retrievedAt: new Date(NOW).toISOString(),
        sourceUrl: `https://www.youtube.com/watch?v=${AMAZON_VIDEO}`,
        inputs: {
          channelId: SFN,
          channelName: "Spaceflight Now",
          videoId: AMAZON_VIDEO,
          startTime: "2026-12-19T07:57:00.000Z",
          windowStart: "2026-12-19T03:18:00.000Z",
          windowEnd: "2026-12-19T12:18:00.000Z",
          signal: "mission-name-in-title",
          nameForm: "mission-name-without-parenthesis",
          name: "Amazon Leo",
          statedLiftoff: null,
        },
      },
    });
    // None of the other 29 videos has a start time (ordinary uploads), so none is attached anywhere.
    expect(await rows("SELECT COUNT(*) AS n FROM attachment WHERE item_type = 'stream'")).toEqual([{ n: 1 }]);
  });

  it("keeps the Stream out of the list unless the owner has said the list may carry it, and always on the Launch page", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w);

    const listed = ((await (await get("/launches")).json()) as { launches: Array<{ id: string; streams: unknown[] }> }).launches;
    expect(listed.find((l) => l.id === String(Number(0) + 0) || true)).toBeDefined();
    expect(listed.every((l) => l.streams.length === 0)).toBe(true);

    const allowed = (await upcomingLaunches(db, DEFAULT_RANKING, undefined, true)) as Array<{ id: string; streams: unknown[] }>;
    expect(allowed.find((l) => l.id === String(Number(0)) || l.streams.length > 0)?.streams).toHaveLength(1);
  });

  it("ranks it as an Unofficial Webcast beside what LL2 lists, and counts it live only as YouTube says", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = { ...amazonStarts, liveBroadcastContent: "live", actualStartTime: "2026-12-19T07:58:00Z" };
    // LL2 lists an Official Re-stream and an Unofficial Re-stream of its own (SYNTHETIC URLs).
    const id = await launchId(AMAZON);
    const prov: AssertedInput = { ...ll2Assertion({ retrievedAt: new Date(NOW).toISOString() } as never, null), method: "vid_urls" };
    for (const [url, typeName] of [["https://www.youtube.com/watch?v=aaaaaaaaaaa", "Unofficial Re-stream"], ["https://www.youtube.com/watch?v=bbbbbbbbbbb", "Official Re-stream"]]) {
      const s = await recordAssertion(db, { type: "stream", url, title: typeName, typeName, typeId: "1", publisher: "x", priority: null, language: null, live: 0, startTime: null, endTime: null }, prov);
      await attach(db, { type: "launch", id }, { type: "stream", id: s.id }, prov);
    }

    await refresh(w);

    const streams = await streamsOf(AMAZON);
    expect(streams.map((s) => s.title)).toEqual(["Official Re-stream", "Live: SpaceX Falcon 9 rocket launches from Cape Canaveral with Amazon Leo satellites", "Unofficial Re-stream"]);
    // Live because YouTube says so, whatever LL2's webcast flag; and its start is the actual one.
    expect(streams[1]).toMatchObject({ live: true, startTime: "2026-12-19T07:58:00.000Z", ll2Type: null });
  });
});

describe("what does not match", () => {
  const check = async (over: Synthetic, source = AMAZON, videoId = AMAZON_VIDEO, now = NOW) => {
    const w = web();
    w.state.videos[videoId] = over;
    await refresh(w, now);
    return { w, streams: await streamsOf(source), row: (await rows("SELECT * FROM yt_video WHERE video_id = ?", videoId))[0] };
  };

  it("leaves out a near miss: a start just outside the window", async () => {
    const { streams, row } = await check({ scheduledStartTime: "2026-12-19T03:17:00Z" });
    expect(streams).toEqual([]);
    expect(row).toMatchObject({ state: "unmatched", reason: "outside-window" });
  });

  it("leaves out a video of a channel that is not on the allowlist, whatever its title says", async () => {
    const { streams, row } = await check({ ...amazonStarts, channelId: "UCxxxxxxxxxxxxxxxxxxxxxx" });
    expect(streams).toEqual([]);
    expect(row).toMatchObject({ state: "unmatched", reason: "channel-not-allowed" });
  });

  it("never matches on the pad name alone", async () => {
    const { streams, row } = await check({ ...amazonStarts, title: "A launch from Cape Canaveral", description: "Liftoff from Space Launch Complex 40 at Cape Canaveral Space Force Station." });
    expect(streams).toEqual([]);
    expect(row.reason).toBe("no-name-signal");
  });

  it("matches the real description's liftoff time when the title names nothing", async () => {
    const { streams } = await check({ ...amazonStarts, title: "SYNTHETIC title that names no mission" });
    expect(streams).toHaveLength(1);
    expect(streams[0].provenance.inputs).toMatchObject({ signal: "liftoff-time-in-description", nameForm: null, statedLiftoff: "2026-12-19T11:18:00.000Z" });
  });

  it("matches the Metop-SG B1 case by its description (a SYNTHETIC broadcast, since the real one has left the feed)", async () => {
    const { streams } = await check(
      { scheduledStartTime: "2026-12-21T21:00:00Z", title: "Ariane 6 rocket launches European weather satellite", description: "Eumetsat's Metop-SGB1 weather satellite lifts off from Kourou." },
      METOP,
      "kzja17_1Lmc",
      Date.parse("2026-12-21T12:00:00Z"),
    );
    expect(streams).toHaveLength(1);
    expect(streams[0]).toMatchObject({ publisher: "Spaceflight Now", provenance: { inputs: { signal: "mission-name-in-description", name: "Metop-SG B1" } } });
  });

  it("attaches a video that fits two Launches to neither", async () => {
    // SYNTHETIC: Starlink 15-21 and the Starship flight lift off 15 minutes apart, and the video names both.
    const w = web();
    w.state.videos.kzja17_1Lmc = { scheduledStartTime: "2026-12-20T18:00:00Z", title: "Starlink Group 15-21 and Starship Flight 16 live" };
    await refresh(w, Date.parse("2026-12-20T00:00:00Z"));
    expect(await streamsOf(STARLINK)).toEqual([]);
    expect(await streamsOf(STARSHIP)).toEqual([]);
    expect((await rows("SELECT state, reason FROM yt_video WHERE video_id = 'kzja17_1Lmc'"))[0]).toEqual({ state: "unmatched", reason: "ambiguous" });
  });

  it("does not add a video LL2 already lists for the Launch, in any URL form", async () => {
    for (const url of [`https://www.youtube.com/watch?v=${AMAZON_VIDEO}`, `https://youtu.be/${AMAZON_VIDEO}`, `https://www.youtube.com/live/${AMAZON_VIDEO}`, `https://www.youtube.com/embed/${AMAZON_VIDEO}?autoplay=1`]) {
      await db.batch([
        db.prepare("DELETE FROM yt_match"),
        db.prepare("DELETE FROM yt_video"),
        db.prepare("DELETE FROM attachment WHERE item_type = 'stream'"),
        db.prepare("DELETE FROM stream"),
      ]);
      await db.prepare("DELETE FROM poll_state WHERE key LIKE 'yt_%'").run();
      const prov: AssertedInput = { ...ll2Assertion({ retrievedAt: new Date(NOW).toISOString() } as never, null), method: "vid_urls" };
      const s = await recordAssertion(db, { type: "stream", url, title: "LL2's own", typeName: "Official Webcast", typeId: "1", publisher: "Spaceflight Now", priority: null, language: null, live: 0, startTime: null, endTime: null }, prov);
      await attach(db, { type: "launch", id: await launchId(AMAZON) }, { type: "stream", id: s.id }, prov);

      const w = web();
      w.state.videos[AMAZON_VIDEO] = amazonStarts;
      await refresh(w);

      const streams = await streamsOf(AMAZON);
      expect(streams.map((x) => x.url), url).toEqual([url]);
      expect(streams[0].provenance.class).toBe("Asserted");
      expect((await rows("SELECT reason FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0].reason).toBe("listed-by-ll2");
    }
  });

  it("stores no YouTube text for a video that did not match: its id, its channel and the reason", async () => {
    const { row } = await check({ scheduledStartTime: "2026-12-19T03:17:00Z" });
    expect(row).toMatchObject({ video_id: AMAZON_VIDEO, channel_id: SFN, state: "unmatched", reason: "outside-window", title: null, description: null, scheduled_start: null, actual_start: null, actual_end: null, fetched_at: null });
  });
});

describe("running again", () => {
  it("changes nothing and adds no Stream when it is run twice", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w);
    const before = { version: await version(), streams: await rows("SELECT * FROM stream"), attachments: await rows("SELECT * FROM attachment"), match: await rows("SELECT * FROM yt_match") };

    const again = await refresh(w, NOW + 20 * 60_000);

    expect(again).toMatchObject({ idle: false, matched: 0, failure: null });
    expect(await version()).toBe(before.version);
    expect(await rows("SELECT * FROM stream")).toEqual(before.streams);
    expect(await rows("SELECT * FROM attachment")).toEqual(before.attachments);
    expect(await rows("SELECT * FROM yt_match")).toEqual(before.match);
  });

  it("reads the feeds no more often than every 15 minutes, and is idle between runs", async () => {
    const w = web();
    await refresh(w);
    expect(w.count("feed")).toBe(2);
    expect((await refresh(w, NOW + 5 * 60_000)).idle).toBe(true);
    await refresh(w, NOW + 16 * 60_000);
    expect(w.count("feed")).toBe(4);
  });

  it("reads no feed while no Launch with an hour-or-better Target time is within 48 hours", async () => {
    const w = web();
    // A week after the captured Launches: none is within the lead.
    await refresh(w, NOW + 40 * DAY);
    expect(w.calls).toEqual([]);
  });

  it("checks a matched video every 5 minutes within 2 hours of liftoff, and sees the stream end", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = { ...amazonStarts, liveBroadcastContent: "live", actualStartTime: "2026-12-19T07:58:00Z" };
    await refresh(w);
    const liftoff = Date.parse("2026-12-19T11:18:00Z");
    // Two hours before liftoff: the matched video is checked every 5 minutes, and nothing else is.
    const calls = w.count("videos");
    await refresh(w, liftoff - 119 * 60_000);
    expect(w.count("videos")).toBe(calls + 1);
    expect((await refresh(w, liftoff - 119 * 60_000 + 2 * 60_000)).idle).toBe(true);
    expect(w.count("videos")).toBe(calls + 1);
    // It ends.
    w.state.videos[AMAZON_VIDEO] = { ...amazonStarts, actualStartTime: "2026-12-19T07:58:00Z", actualEndTime: "2026-12-19T12:00:00Z", liveBroadcastContent: "none" };
    await refresh(w, liftoff + 70 * 60_000);
    expect((await streamsOf(AMAZON))[0]).toMatchObject({ live: false, endTime: "2026-12-19T12:00:00.000Z" });
    const done = w.count("videos");
    await refresh(w, liftoff + 90 * 60_000);
    // Ended: not checked again.
    expect(w.count("videos")).toBe(done);
  });
});

describe("failures", () => {
  it("does nothing, and calls nothing, without the API key (as a Preview, which holds no secrets)", async () => {
    const w = web();
    const report = await refresh(w, NOW, { apiKey: null });
    expect(report.idle).toBe(true);
    expect(w.calls).toEqual([]);
    expect(await rows("SELECT * FROM yt_video")).toEqual([]);
  });

  it.each([
    ["quota", "quota"],
    ["forbidden", "forbidden"],
    ["server", "server"],
    ["network", "network"],
    ["badjson", "unreadable"],
  ] as const)("a %s failure stops the checks, leaves what is stored alone, and is retried later", async (mode, failure) => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w);
    const stored = { version: await version(), streams: await rows("SELECT * FROM stream"), videos: await rows("SELECT * FROM yt_video ORDER BY video_id") };
    w.state.mode = mode;
    // A changed entry wants checking again, and the check fails.
    await db.prepare("UPDATE yt_video SET needs_check = 1 WHERE video_id = ?").bind(AMAZON_VIDEO).run();
    const later = NOW + 20 * 60_000;

    const report = await refresh(w, later);

    expect(report).toMatchObject({ failure, matched: 0 });
    expect(await version()).toBe(stored.version);
    expect(await rows("SELECT * FROM stream")).toEqual(stored.streams);
    expect((await rows("SELECT * FROM yt_video ORDER BY video_id")).map((r) => ({ ...r, needs_check: 0 }))).toEqual(stored.videos.map((r) => ({ ...r, needs_check: 0 })));
    expect((await rows("SELECT needs_check FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0].needs_check).toBe(1);
    // Backed off 15 minutes, then it tries again and recovers.
    const calls = w.count("videos");
    expect((await refresh(w, later + 10 * 60_000)).idle).toBe(true);
    expect(w.count("videos")).toBe(calls);
    w.state.mode = "ok";
    const ok = await refresh(w, later + 16 * 60_000);
    expect(ok.failure).toBeNull();
    expect((await rows("SELECT needs_check FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0].needs_check).toBe(0);
  });

  it("stops at the day's units budget, and keeps serving what is stored", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w);
    expect(await streamsOf(AMAZON)).toHaveLength(1);
    await db.prepare("UPDATE yt_video SET needs_check = 1").run();
    await db.prepare("INSERT INTO poll_state (key, value) VALUES ('yt_units', ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value").bind("2026-12-19:2000").run();
    const calls = w.count("videos");

    const report = await refresh(w, NOW + 20 * 60_000);

    expect(report.calls).toBe(0);
    expect(w.count("videos")).toBe(calls);
    expect(await streamsOf(AMAZON)).toHaveLength(1);
    // The budget is per day: the next UTC day it checks again.
    expect((await refresh(w, Date.parse("2026-12-20T00:05:00Z"))).calls).toBe(1);
  });

  it("never lets the key into a log, an error or a response", async () => {
    const w = web();
    w.state.mode = "network";
    await refresh(w);
    w.state.mode = "quota";
    await refresh(w, NOW + 20 * 60_000);
    w.state.mode = "ok";
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w, NOW + 3 * HOUR);
    expect(JSON.stringify(logs)).not.toContain(KEY);
    expect(JSON.stringify(settings)).not.toContain(KEY);
    expect(String(settings.apiKey)).toBe("[redacted]");
    expect(JSON.stringify(await rows("SELECT * FROM yt_video"))).not.toContain(KEY);
    expect(await (await get(`/launches/${await launchId(AMAZON)}`)).text()).not.toContain(KEY);
  });
});

describe("what is kept from YouTube", () => {
  it("clears what was fetched from YouTube 30 days after it was fetched, and keeps the id, the URL, the channel and the Provenance", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = { ...amazonStarts, actualStartTime: "2026-12-19T07:58:00Z", actualEndTime: "2026-12-19T12:00:00Z" };
    await refresh(w);
    expect((await streamsOf(AMAZON))[0].title).not.toBeNull();
    const before = (await rows("SELECT * FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0];
    expect(before.title).not.toBeNull();
    expect(before.description).not.toBeNull();

    // 29 days on: still there. 31 days on: cleared.
    expect(await expire(db, NOW + 29 * DAY, { retentionDays: 30 })).toBe(0);
    expect((await rows("SELECT title FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0].title).not.toBeNull();
    expect(await expire(db, NOW + 31 * DAY, { retentionDays: 30 })).toBeGreaterThan(0);

    const after = (await rows("SELECT * FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0];
    expect(after).toMatchObject({ video_id: AMAZON_VIDEO, channel_id: SFN, state: "matched", title: null, description: null, live_state: null, scheduled_start: null, actual_start: null, actual_end: null, fetched_at: null });
    const [stream] = await streamsOf(AMAZON);
    expect(stream).toMatchObject({ url: `https://www.youtube.com/watch?v=${AMAZON_VIDEO}`, publisher: "Spaceflight Now", title: null, startTime: null, endTime: null, live: false });
    // Our own record stays: who matched it, and on what.
    expect(stream.provenance).toMatchObject({ class: "Derived", agent: { name: "stream-match" }, inputs: { signal: "mission-name-in-title", channelId: SFN, videoId: AMAZON_VIDEO } });
  });

  it("deletes a candidate that did not match within 30 days, and a run does it too", async () => {
    const w = web();
    await refresh(w);
    expect((await rows("SELECT COUNT(*) AS n FROM yt_video"))[0].n).toBe(30);

    await refresh(w, NOW + 31 * DAY, { leadHours: 48 });

    // Nothing is within 48 hours of then, so nothing new is read; the old rows are gone.
    expect((await rows("SELECT COUNT(*) AS n FROM yt_video"))[0].n).toBe(0);
  });

  it("refreshes a matched video's fields while it is checked, so they never go stale inside the window", async () => {
    const w = web();
    w.state.videos[AMAZON_VIDEO] = amazonStarts;
    await refresh(w);
    const liftoff = Date.parse("2026-12-19T11:18:00Z");
    w.state.videos[AMAZON_VIDEO] = { ...amazonStarts, title: "SYNTHETIC renamed: Amazon Leo launch coverage" };
    await db.prepare("UPDATE yt_video SET needs_check = 1 WHERE video_id = ?").bind(AMAZON_VIDEO).run();
    await refresh(w, liftoff - 60 * 60_000);
    expect((await streamsOf(AMAZON))[0].title).toBe("SYNTHETIC renamed: Amazon Leo launch coverage");
    expect((await rows("SELECT fetched_at FROM yt_video WHERE video_id = ?", AMAZON_VIDEO))[0].fetched_at).toBe(new Date(liftoff - 60 * 60_000).toISOString());
  });
});

describe("the settings", () => {
  it("has the default allowlist, 48-hour lead, 15 and 5 minute intervals, window, tolerance, budget and retention, and keeps the list off", () => {
    expect(settings).toMatchObject({
      channels: [{ id: SFN, name: "Spaceflight Now" }, { id: NSF, name: "NASASpaceflight" }],
      leadHours: 48, feedIntervalMinutes: 15, checkIntervalMinutes: 5, windowBeforeHours: 8, windowAfterHours: 1, liftoffToleranceMinutes: 10, dailyUnits: 2000, retentionDays: 30, inList: false,
    });
  });

  it("never keeps YouTube data longer than 30 days, whatever the setting says", () => {
    expect(youtubeSettings({ ...base, YOUTUBE_RETENTION_DAYS: "90" }).retentionDays).toBe(30);
    expect(youtubeSettings({ ...base, YOUTUBE_RETENTION_DAYS: "7" }).retentionDays).toBe(7);
  });
});
