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
