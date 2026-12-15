package app.rocketjunkie.watch

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.core.app.OnPictureInPictureModeChangedProvider
import androidx.core.app.OnUserLeaveHintProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer

private fun Context.activity(): ComponentActivity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}

/** True while the app is in a picture-in-picture window, where the page shows the player and nothing else. */
@Composable
fun rememberInPictureInPicture(): Boolean {
    val activity = LocalContext.current.activity()
    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode ?: false) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        (activity as? OnPictureInPictureModeChangedProvider)?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { (activity as? OnPictureInPictureModeChangedProvider)?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/**
 * While [enabled], leaving the app by Home or Recents shrinks the player to a picture-in-picture window
 * rather than going away. Best effort: a phone without the feature, or one that refuses, just leaves the
 * app as it would anyway, and the player pauses.
 */
@Composable
fun PictureInPictureWhen(enabled: Boolean) {
    val activity = LocalContext.current.activity()
    val enabledNow by rememberUpdatedState(enabled)
    DisposableEffect(activity) {
        val onLeave = Runnable {
            val a = activity ?: return@Runnable
            if (!enabledNow || !a.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return@Runnable
            try {
                a.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: IllegalStateException) {
                // Not allowed right now; the app goes to the background as usual.
            } catch (e: IllegalArgumentException) {
                // The phone rejected the window's shape.
            }
        }
        (activity as? OnUserLeaveHintProvider)?.addOnUserLeaveHintListener(onLeave)
        onDispose { (activity as? OnUserLeaveHintProvider)?.removeOnUserLeaveHintListener(onLeave) }
    }
}
