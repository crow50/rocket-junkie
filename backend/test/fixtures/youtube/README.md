# YouTube fixtures (#9)

- `feed-spaceflight-now.xml` and `feed-nasaspaceflight.xml` are **real**: each channel's public RSS feed
  (`https://www.youtube.com/feeds/videos.xml?channel_id=...`), fetched on 2026-12-26 and kept whole. Each holds the channel's 15 newest
  videos then. Among them is Spaceflight Now's broadcast of the Amazon Leo (LF-04) launch, `DS0Njsyy3ts`, whose description states
  "(1118 UTC)".
- There is **no real `videos.list` response** yet: it needs the owner's API key (the issue's owner step: `curl ".../videos?part=snippet,liveStreamingDetails&id=DS0Njsyy3ts&key=$YT_KEY"`).
  Until it is committed here, the tests build `videos.list` responses in `test/youtube-refresh.test.ts`, in the shape of the API reference, from the
  real feed entries' titles and descriptions, with start times that the tests choose. Every such response is labelled SYNTHETIC there.
- A few videos are made up whole (the Metop-SG B1 broadcast, whose real entry has left the feed) and labelled SYNTHETIC in the tests.
- No fixture holds a key. The tests use `test-key-not-a-real-key`.
