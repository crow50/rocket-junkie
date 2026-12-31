// The pure rules about Streams (#7): how one can be played, which are hidden by default and what
// order they are listed in. Applied to any Stream, however it came to be attached. Terms follow
// CONTEXT.md.

/** How a client can play a Stream. `direct` is reserved in the contract and never produced in v1. */
export type PlaybackKind = "youtube" | "direct" | "open_link";

function parse(url: string): URL | null {
  try {
    return new URL(url);
  } catch {
    return null;
  }
}

const YOUTUBE_HOSTS = new Set(["youtube.com", "www.youtube.com", "m.youtube.com", "www.youtube-nocookie.com"]);
const VIDEO_ID = /^[A-Za-z0-9_-]{11}$/;
/** Embed paths that look like a video id but name a playlist or a channel's live page. */
const NOT_VIDEOS = new Set(["videoseries", "live_stream"]);

/** The YouTube video a URL names, or null. Decided by host and URL shape only. */
function youtubeVideoId(url: URL): string | null {
  const host = url.hostname;
  const path = url.pathname.split("/").slice(1);
  let id: string | null = null;
  if (host === "youtu.be") id = path[0];
  else if (YOUTUBE_HOSTS.has(host)) {
    if (url.pathname === "/watch") id = url.searchParams.get("v");
    else if (path[0] === "live" || path[0] === "embed") id = path[1] ?? null;
  }
  return id && VIDEO_ID.test(id) && !NOT_VIDEOS.has(id) ? id : null;
}

/** The YouTube video id a URL names, in any of its forms (watch, youtu.be, live, embed), or null. */
export function videoIdOf(url: string): string | null {
  const parsed = parse(url);
  return parsed ? youtubeVideoId(parsed) : null;
}

/** `youtube` only when a video id can be extracted; anything else is opened as a link. */
export function playbackKind(url: string): PlaybackKind {
  const parsed = parse(url);
  return parsed && youtubeVideoId(parsed) ? "youtube" : "open_link";
}

const X_DOMAINS = ["x.com", "twitter.com"];
const HIDDEN_X = "Links to X (x.com, twitter.com) are hidden by default";

/** Why a Stream is hidden by default, or null if it is not. Matched by host, never publisher. */
export function hiddenReason(url: string): string | null {
  const host = parse(url)?.hostname;
  if (host && X_DOMAINS.some((d) => host === d || host.endsWith(`.${d}`))) return HIDDEN_X;
  return null;
}

/** How Streams are ordered (settings). */
export interface StreamRanking {
  /** LL2 type names, best first. A type not listed comes after them all. */
  typeOrder: string[];
  /** Streams with one of these types or publishers, matched exactly, come last of all. */
  lastTypes: string[];
  lastPublishers: string[];
  /** Which way LL2's priority runs. The evidence conflicts, so it is a setting. */
  higherPriorityFirst: boolean;
}

export const DEFAULT_RANKING: StreamRanking = {
  typeOrder: [
    "Official Webcast",
    "Official Re-stream",
    "Unofficial Webcast",
    "Unofficial Re-stream",
    "Technical Webcast",
    "24/7 Live Feed",
    "Web Conference",
    "Video",
  ],
  lastTypes: ["Recap"],
  // Their post-launch summary videos, which LL2 types as Unofficial Re-stream.
  lastPublishers: ["The Space Devs"],
  higherPriorityFirst: true,
};

/** What ranking looks at. */
export interface Rankable {
  typeName: string | null;
  publisher: string | null;
  priority: number | null;
  live: boolean;
  startTime: string | null;
}

/** Like `a - b`, but safe for two infinities. */
const compare = (a: number, b: number) => (a < b ? -1 : a > b ? 1 : 0);

/** The Streams in the order they are listed. */
export function rankStreams<T extends Rankable>(streams: T[], ranking: StreamRanking): T[] {
  const unseen = ranking.typeOrder.length;
  const group = (s: Rankable) => {
    if (ranking.lastTypes.includes(s.typeName ?? "") || ranking.lastPublishers.includes(s.publisher ?? "")) return unseen + 1;
    const known = ranking.typeOrder.indexOf(s.typeName ?? "");
    return known === -1 ? unseen : known;
  };
  // A Stream with no priority follows those with one, whichever way priority runs.
  const rank = (s: Rankable) => (s.priority === null ? Infinity : ranking.higherPriorityFirst ? -s.priority : s.priority);
  const start = (s: Rankable) => (s.startTime === null ? Infinity : Date.parse(s.startTime));
  return [...streams].sort(
    (a, b) =>
      group(a) - group(b) || compare(rank(a), rank(b)) || Number(b.live) - Number(a.live) || compare(start(a), start(b)),
  );
}

/** Input needed to build and rank one wire-format Stream entry for Launches or Events (#223). */
export interface FormatStreamInput<P> {
  id: number | string;
  url: string;
  title: string | null;
  publisher: string | null;
  typeId: string | null;
  typeName: string | null;
  /** Optional ranking type override (e.g., third-party YouTube streams rank as Unofficial Webcast while keeping `ll2Type: null`). */
  rankTypeName?: string | null;
  priority: number | null;
  language: string | null;
  hiddenReason: string | null;
  live: boolean;
  startTime: string | null;
  endTime: string | null;
  provenance: P;
}

/** Format and rank Streams into the read API's wire shape, shared by Launches and Events (#223). */
export function formatRankedStreams<P>(items: FormatStreamInput<P>[], ranking: StreamRanking) {
  const rankable = items.map((s) => ({
    json: {
      id: String(s.id),
      url: s.url,
      title: s.title,
      publisher: s.publisher,
      // LL2's own classification, repeated as given: we never call a Stream official ourselves.
      ll2Type: s.typeName === null ? null : { id: s.typeId, name: s.typeName },
      language: s.language,
      playbackKind: playbackKind(s.url),
      hidden: s.hiddenReason !== null,
      hiddenReason: s.hiddenReason,
      live: s.live,
      startTime: s.startTime,
      endTime: s.endTime,
      provenance: s.provenance,
    },
    typeName: s.rankTypeName !== undefined ? s.rankTypeName : s.typeName,
    publisher: s.publisher,
    priority: s.priority,
    live: s.live,
    startTime: s.startTime,
  }));
  return rankStreams(rankable, ranking).map((s) => s.json);
}
