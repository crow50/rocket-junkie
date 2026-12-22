package app.rocketjunkie.watch

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import java.io.ByteArrayInputStream
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.rocketjunkie.R
import app.rocketjunkie.theme.SkyText
import kotlinx.coroutines.delay

/**
 * What plays one YouTube video inside the app. A screen asks for it through [LocalStreamPlayer], so a
 * test can put a fake in its place and never touch the network or a WebView.
 */
fun interface StreamPlayer {
    /** Plays [videoId] when it enters the composition, and reports a failure by its YouTube error code. */
    @Composable
    fun Player(videoId: String, onError: (Int) -> Unit, modifier: Modifier)
}

val LocalStreamPlayer = staticCompositionLocalOf<StreamPlayer> { WebViewStreamPlayer }

private const val TAG = "StreamPlayer"

/** How long after the player reports ready that it is shown, to give YouTube time to paint its first image. */
private const val REVEAL_AFTER_READY_MILLIS = 700L

/** How long the player's page has to report that YouTube's player is ready. */
private const val READY_WITHIN_MILLIS = 15_000L

/** YouTube's embedded player in a WebView, loaded the way YouTube asks (see [PlayerPage]). */
object WebViewStreamPlayer : StreamPlayer {
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Player(videoId: String, onError: (Int) -> Unit, modifier: Modifier) {
        val context = LocalContext.current
        val uris = LocalUriHandler.current
        val onErrorNow by rememberUpdatedState(onError)
        val openOutside by rememberUpdatedState({ url: String -> openWebPage(uris, url) })
        var ready by remember { mutableStateOf(false) }
        val readyNow = { ready = true }
        // Set while the player is full screen: the view the page handed over and how to give it back.
        var fullScreen by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
        val main = remember { Handler(Looper.getMainLooper()) }
        // One page for as long as the player is on screen: another video is asked for by script, not by
        // building a new WebView, which would flash the screen and has to be torn down.
        val webView = remember {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // The user has just chosen to watch, so the video may start without another tap.
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                setBackgroundColor(android.graphics.Color.BLACK)
                // Hidden until the player is ready: see the reveal below.
                alpha = 0f
                // Drawn into a layer of its own size, so its first frames cannot spill over the page around it.
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                // Every frame of the page can reach this, including YouTube's; all it can do is report
                // that the player is ready or give an error code.
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onReady() {
                            main.post { readyNow() }
                        }

                        @JavascriptInterface
                        fun onError(code: Int) {
                            main.post { onErrorNow(code) }
                        }
                    },
                    PlayerPage.BRIDGE,
                )
                webViewClient = object : WebViewClient() {
                    // The player is the whole page. A tap that would take the page elsewhere, such as the
                    // YouTube logo, opens outside the app instead.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return false
                        openOutside(request.url.toString())
                        return true
                    }

                    // The page or YouTube's script could not be loaded (no network, blocked): say so, so the
                    // user is not left with a black box.
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        val script = request.url.host?.endsWith("youtube.com") == true && request.url.path == "/iframe_api"
                        if (request.isForMainFrame || script) {
                            Log.w(TAG, "Player load failed: ${request.url} ${error.description}")
                            main.post { onErrorNow(StreamPlayback.PAGE_ERROR) }
                        }
                    }

                    // The page's made-up address has no favicon to fetch; answer here instead of failing a lookup.
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        if (request.url.path == "/favicon.ico" && request.url.host == context.packageName) {
                            WebResourceResponse("image/x-icon", null, 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                        } else {
                            null
                        }

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        main.post { onErrorNow(StreamPlayback.PAGE_ERROR) }
                        return true
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                        fullScreen = view to callback
                    }

                    override fun onHideCustomView() {
                        fullScreen = null
                    }
                }
                loadDataWithBaseURL(
                    PlayerPage.baseUrl(context.packageName),
                    PlayerPage.html(videoId, context.packageName),
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }
        // Another video on the page that is already there.
        var shown by remember { mutableStateOf(videoId) }
        LaunchedEffect(videoId) {
            if (videoId != shown) {
                shown = videoId
                webView.evaluateJavascript(PlayerPage.loadScript(videoId), null)
            }
        }
        // A page that never reports ready (YouTube unreachable, or the player never started) would be a
        // black box with no way out; after a while it says so instead.
        LaunchedEffect(webView) {
            delay(READY_WITHIN_MILLIS)
            if (!ready) onErrorNow(StreamPlayback.NEVER_READY)
        }
        // Playing in the background is not allowed, so leaving the screen pauses the video; coming back
        // does not start it again. A picture-in-picture window only pauses the activity, so it plays on.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(webView, lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        webView.evaluateJavascript(PlayerPage.PAUSE_SCRIPT, null)
                        webView.onPause()
                    }
                    Lifecycle.Event.ON_START -> webView.onResume()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        // Destroyed only once it is off the screen: destroying a WebView that is still attached is an error.
        // Until the player is ready the WebView draws nothing: its first frame can be a black page-sized
        // rectangle before it has been laid out. Whatever the caller put behind the player shows meanwhile.
        // "Ready" comes before YouTube has painted its first image, so the reveal waits a moment and fades in.
        // The alpha is set from the animation's own callback. Animation state that is only read in a SideEffect
        // never recomposes anything, which left the player invisible until something else did (#85).
        var revealed by remember { mutableStateOf(false) }
        LaunchedEffect(ready) {
            if (ready) {
                delay(REVEAL_AFTER_READY_MILLIS)
                revealed = true
                animate(0f, 1f, animationSpec = tween(250)) { value, _ -> webView.alpha = value }
            }
        }
        Box(modifier = modifier) {
            // Behind the player, never over it: it says the player is on its way, and goes once it is shown.
            if (!revealed) Loading(Modifier.align(Alignment.Center))
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize().clipToBounds(), onRelease = { it.destroy() })
        }
        fullScreen?.let { (view, callback) ->
            Dialog(
                onDismissRequest = {
                    callback.onCustomViewHidden()
                    fullScreen = null
                },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    private fun Loading(modifier: Modifier) {
        Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(color = SkyText)
            Text(stringResource(R.string.player_loading), color = SkyText)
        }
    }

    private fun openWebPage(uris: androidx.compose.ui.platform.UriHandler, url: String) {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return
        try {
            uris.openUri(url)
        } catch (e: IllegalArgumentException) {
            // No app on the phone can open it.
        }
    }
}
