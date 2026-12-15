# Watching a Stream in the app (#13)

How the Launch page plays a Stream, and the YouTube rules it follows. The rules were read from YouTube's
pages on 2026-12-15: the [IFrame Player API reference](https://developers.google.com/youtube/iframe_api_reference),
[Required Minimum Functionality](https://developers.google.com/youtube/terms/required-minimum-functionality)
and the [Developer Policies](https://developers.google.com/youtube/terms/developer-policies). The 2026
revisions listed on the revision-history page (1 June and 4 May) concern analytics data storage, not players.

| Rule | What the app does |
| --- | --- |
| Identify the app with a `Referer` of `https://<app id>`; without it the player fails with error 153. | `PlayerPage` is loaded with `loadDataWithBaseURL` and base URL `https://app.rocketjunkie`, and passes the same value as the player's `origin`. |
| The player's viewport is at least 200 x 200. | It is the page's width at 16:9. |
| Nothing is drawn over any part of the player, and the player is not modified. | The title, Live pill, info button and "Open in YouTube" sit beneath it. It has no rounded clip, tint or controls of ours. |
| An autoplaying player starts only when more than half of it is visible; one per screen. | A tap on Watch (or on another Stream) starts it and scrolls the page to the top. There is only one player. |
| Videos the owner does not allow embedding fail with 101 or 150 (100 if removed or private). | Any player error shows a message and an "Open in YouTube" button; it opens `https://www.youtube.com/watch?v=<id>`. |
| A player that never starts is not left as a black box. | The page reports when YouTube's player is ready. If its load fails, or 15 s pass without it, the panel shows the same "Open in YouTube" fallback. In a debug build a line under the player shows the last things the page said (page loaded, iframe api ready, player ready, state, HTTP and load errors); `adb logcat -s StreamPlayer` has the console. |
| No background playback. | The video is paused when the activity stops, and not resumed on return. A picture-in-picture window only pauses the activity, so it keeps playing. |

## Which Streams play in the app

`StreamPlayback.of` decides. A Stream plays in the app when the API marks it `youtube` and a video id can be read
from a YouTube address (`watch?v=`, `youtu.be/`, `/live/`, `/embed/`). Anything else opens outside the app, as before.
Streams marked hidden (links to X) are never offered. The picker keeps the API's ranking. Picking another Stream
makes it the one at the top; the same WebView is asked for the new video, not rebuilt.

A Stream is labelled with LL2's own type name when LL2 gave one, and "Third-party · matched by us" when we matched it.
We never call a Stream official ourselves.

## Picture-in-picture

Best effort. While a video is playing, leaving by Home or Recents asks for a 16:9 window. A phone without the feature, or
one that refuses, simply pauses the video. In the window the page shows only the player.

## Owner's steps

Real playback cannot be automated. On a real phone: play one live Stream and one replay, try a video that cannot be
embedded, and try picture-in-picture. Until then #13 stays open.
