package app.rocketjunkie.watch

/**
 * The page the in-app player loads: YouTube's IFrame Player API with one video.
 *
 * YouTube asks every embedded player to identify its app through the `Referer` header, in the form
 * `https://<app id>`; without it the player fails with error 153. Loading this page with that address as
 * its base URL (`loadDataWithBaseURL`) is how the WebView sends it. Nothing else is added to the player:
 * no overlay, no change to its controls. It starts playing at once, so the caller shows it only after the user has chosen to watch.
 */
object PlayerPage {
    /** The name the page calls to tell the app a video could not be played. */
    const val BRIDGE = "RocketJunkiePlayer"

    /** The address the page is loaded as, which is what YouTube sees as the Referer. */
    fun baseUrl(appId: String) = "https://$appId"

    fun html(videoId: String, appId: String): String {
        require(StreamPlayback.isVideoId(videoId)) { "Not a YouTube video id" }
        return """
            <!DOCTYPE html>
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            html,body{margin:0;background:#000;overflow:hidden}
            /* The API swaps the div for an iframe that keeps its id. Fixed to the viewport, it fills the
               WebView without depending on a percentage height, which measured 0 on a real phone. */
            #player,iframe{position:fixed;top:0;left:0;width:100%;height:100%;border:0}
            </style>
            </head><body>
            <div id="player"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
            var player;
            var wanted = '$videoId';
            // The app asks for another video without rebuilding the page.
            function loadVideo(id) {
              wanted = id;
              if (player && player.loadVideoById) { player.loadVideoById(id); }
            }
            function say(text) { $BRIDGE.onLog(String(text)); }
            window.onerror = function (message) {
              say('script error: ' + message);
              $BRIDGE.onError(${StreamPlayback.PAGE_ERROR});
            };
            say('page loaded');
            // For finding out why a video draws nothing: how big the player is and what it knows of the video.
            function probe() {
              setTimeout(function () {
                try {
                  var f = document.querySelector('iframe');
                  var r = f ? f.getBoundingClientRect() : null;
                  var d = player.getVideoData ? player.getVideoData() : {};
                  say('iframe ' + (r ? Math.round(r.width) + 'x' + Math.round(r.height) : 'none') +
                    ' page ' + innerWidth + 'x' + innerHeight + ' live=' + d.isLive +
                    ' state=' + player.getPlayerState() + ' title=' + d.title);
                } catch (e) { say('probe failed: ' + e); }
              }, 4000);
            }
            function onYouTubeIframeAPIReady() {
              say('iframe api ready');
              player = new YT.Player('player', {
                width: '100%', height: '100%', videoId: wanted,
                playerVars: { playsinline: 1, autoplay: 1, rel: 0, origin: '${baseUrl(appId)}' },
                events: {
                  onReady: function () { say('player ready'); $BRIDGE.onReady(); probe(); },
                  onStateChange: function (e) { say('state ' + e.data); },
                  onError: function (e) { $BRIDGE.onError(e.data); }
                }
              });
            }
            </script>
            </body></html>
        """.trimIndent()
    }

    /** Asks the loaded page to play another video. */
    fun loadScript(videoId: String): String {
        require(StreamPlayback.isVideoId(videoId)) { "Not a YouTube video id" }
        return "loadVideo('$videoId');"
    }

    /** Pauses the video; the page is left as it is. */
    const val PAUSE_SCRIPT = "if (window.player && player.pauseVideo) { player.pauseVideo(); }"
}
