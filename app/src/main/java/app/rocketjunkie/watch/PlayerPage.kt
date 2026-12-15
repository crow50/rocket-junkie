package app.rocketjunkie.watch

/**
 * The page the in-app player loads: YouTube's IFrame Player API with one video.
 *
 * YouTube asks every embedded player to identify its app through the `Referer` header, in the form
 * `https://<app id>`; without it the player fails with error 153. Loading this page with that address as
 * its base URL (`loadDataWithBaseURL`) is how the WebView sends it. Nothing else is added to the player:
 * no overlay, no change to its controls, and no autoplay until [html] is asked for one.
 */
object PlayerPage {
    /** The name the page calls to tell the app a video could not be played. */
    const val BRIDGE = "RocketJunkiePlayer"

    private val videoId = Regex("[A-Za-z0-9_-]{11}")

    /** The address the page is loaded as, which is what YouTube sees as the Referer. */
    fun baseUrl(appId: String) = "https://$appId"

    fun html(videoId: String, appId: String): String {
        require(this.videoId.matches(videoId)) { "Not a YouTube video id" }
        return """
            <!DOCTYPE html>
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body{margin:0;height:100%;background:#000}#player{width:100%;height:100%}</style>
            </head><body>
            <div id="player"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
            var player;
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                width: '100%', height: '100%', videoId: '$videoId',
                playerVars: { playsinline: 1, autoplay: 1, rel: 0, origin: '${baseUrl(appId)}' },
                events: { onError: function (e) { $BRIDGE.onError(e.data); } }
              });
            }
            </script>
            </body></html>
        """.trimIndent()
    }

    /** Pauses the video; the page is left as it is. */
    const val PAUSE_SCRIPT = "if (window.player && player.pauseVideo) { player.pauseVideo(); }"
}
