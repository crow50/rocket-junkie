package app.rocketjunkie.watch

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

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

/** YouTube's embedded player in a WebView, loaded the way YouTube asks (see [PlayerPage]). */
object WebViewStreamPlayer : StreamPlayer {
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Player(videoId: String, onError: (Int) -> Unit, modifier: Modifier) {
        val context = LocalContext.current
        val uris = LocalUriHandler.current
        val onErrorNow by rememberUpdatedState(onError)
        val openOutside by rememberUpdatedState({ url: String -> openWebPage(uris, url) })
        // Set while the player is full screen: the view the page handed over and how to give it back.
        var fullScreen by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
        val webView = remember(videoId) {
            val main = Handler(Looper.getMainLooper())
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // The user has just chosen to watch, so the video may start without another tap.
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                setBackgroundColor(android.graphics.Color.BLACK)
                // Every frame of the page can reach this, including YouTube's; all it can do is report an error code.
                addJavascriptInterface(
                    object {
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

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        main.post { onErrorNow(-1) }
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
            onDispose {
                lifecycle.removeObserver(observer)
                webView.destroy()
            }
        }
        AndroidView(factory = { webView }, modifier = modifier)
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

    private fun openWebPage(uris: androidx.compose.ui.platform.UriHandler, url: String) {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return
        try {
            uris.openUri(url)
        } catch (e: IllegalArgumentException) {
            // No app on the phone can open it.
        }
    }
}
