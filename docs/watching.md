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
| A player that never starts is not left as a black box. | The panel says it is loading, behind the player, until the player is shown. The page reports when YouTube's player is ready. If its load fails, or 15 s pass without it, the panel shows the same "Open in YouTube" fallback. `adb logcat -s StreamPlayer` shows a load failure. |
| No background playback. | The video is paused when the activity stops, and not resumed on return. A picture-in-picture window only pauses the activity, so it keeps playing. |

## The notice before the first video (#172)

The player is YouTube's, so watching in the app loads YouTube's code: YouTube (Google) can see the phone's IP address and may
store cookies on it. Two things follow:

- **Privacy-enhanced mode.** `PlayerPage` passes `host: https://www.youtube-nocookie.com` to the IFrame API, so the player's frame
  comes from YouTube's privacy-enhanced host, which stores nothing about a visitor until the video is played. The API script itself
  is still loaded from `www.youtube.com/iframe_api`: that is YouTube's only address for it.
- **A notice, once.** Before the first video would play in the app (from Watch, a picker row, or a page opened already on a stream
  from the Live now strip or an alert), a sheet says what loading the player means, with **Watch here**, **Open in YouTube
  instead** and **Cancel**. The first two are remembered on this phone only (`WatchChoices`, the `watch` preferences; nothing is
  sent to us and nothing is counted). After Watch here, videos play in the app with no further notice. After Open in YouTube
  instead, every video that would play in the app opens in YouTube instead (the existing outside path). Cancel starts nothing and
  asks again next time. Settings, "YouTube player notice", says what was chosen and "Show the notice again" forgets it.

**What the WebView stores (checked 27 Dec on the test phone, Android 17, with the debug build of this change; the WebView's own
data was cleared first).** With the notice showing, no WebView page has been loaded and the cookie store holds nothing. After
"Watch here" and about 20 seconds of a live stream playing, the store held five cookies, all on `.youtube.com`: `VISITOR_INFO1_LIVE`,
`VISITOR_PRIVACY_METADATA`, `YSC`, `__Secure-ROLLOUT_TOKEN` and `__Secure-YNID`. So the privacy-enhanced host does not stop YouTube
storing identifiers once a video plays (the player autoplays as soon as it loads, so a load and a play cannot be told apart here);
what keeps them off the phone is that nothing loads until the person has said "Watch here". That is why the notice says YouTube
"may store cookies". The check was a read of `app_webview/Default/Cookies` through `run-as`.

## Which Streams play in the app

`StreamPlayback.of` decides. A Stream plays in the app when the API marks it `youtube` and a video id can be read
from a YouTube address (`watch?v=`, `youtu.be/`, `/live/`, `/embed/`). Anything else opens outside the app, as before.
Streams marked hidden (links to X) are never offered. The picker keeps the API's ranking, with the phone's language
put first (below). Picking another Stream makes it the one at the top; the same WebView is asked for the new video,
not rebuilt.

### Which Stream is shown first (#180)

Before the user picks one, a page shows the first Stream, in that order, that plays in the app; only when none can, the
first Stream. A broadcast can be listed twice, once as a page on the publisher's site (NASA+ for a spacewalk) and once
on YouTube: the YouTube one is what Watch plays, and the page stays in the list as another Stream that opens outside the
app. A Stream the user picked, or one the Live now strip passed in, always wins over this default.

### The same Stream from the card, the strip and the page (#90)

The Next up card's **Watch** opens the Launch's page with the first showable Stream, in the picker's order, that plays in the app
(`watchStreamId`, read from the list), so a Stream does the same thing from the card as from the Live now strip and from its own page,
with the notice (#172) before the first video. Only when no Stream can play in the app does Watch open the first one outside,
and its label then reads "Watch ↗" and is announced as "Watch, opens outside the app". A row's chip that says a Stream is listed reads
"Open page to watch": it opens the page and plays nothing.

### The phone's language first

`StreamLanguage.order` reorders the API's ranking on the phone (#7). Groups, in order: Streams whose `language` is the
phone's first preferred language, then its second, and so on; then Streams with no language; then all the rest. Inside
a group the API's order is kept. LL2 gives the language as an English name ("English", "French"); it is matched,
ignoring case, with each device language's English display name, so a name that matches nothing counts as "the rest".
The same order feeds the Launch page's picker and the Watch link and live Stream of the Next up and Live now strip, so
the Stream that opens from either is the same one. The phone's languages are read on the device for this and sent to
no server (the opt-in usage events carry the phone's language as before, see error-reporting.md).

A Stream is labelled with LL2's own type name when LL2 gave one, and "Third-party · matched by us" when we matched it.
We never call a Stream official ourselves.

## Picture-in-picture

Best effort. While a video is playing, leaving by Home or Recents asks for a 16:9 window. A phone without the feature, or
one that refuses, simply pauses the video. In the window the page shows only the player.

## Owner's steps

Real playback cannot be automated. On a real phone: play one live Stream and one replay, try a video that cannot be
embedded, and try picture-in-picture. Until then #13 stays open.
