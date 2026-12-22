package app.crate.player.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.crate.player.settings.Appearance
import app.crate.player.settings.Mode
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun Appearance.isDark(): Boolean = when (mode) {
    Mode.Light -> false
    Mode.Dark -> true
    Mode.FollowPhone -> isSystemInDarkTheme()
}

private class Look(val colours: ColorScheme, val dark: Boolean)

/** Gives everything inside its colours. [onDark] hears whether the screen is dark now. */
@Composable
fun CrateTheme(appearance: Appearance, onDark: (Boolean) -> Unit = {}, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val window = LocalActivity.current?.window
    val dark = appearance.isDark()
    // Everything that makes a difference, so that saving a pair of colours doesn't count as a change.
    val wanted = remember(context, dark, appearance.copy(savedPairs = emptyList(), mode = Mode.FollowPhone)) {
        Look(schemeFor(appearance, dark, context), dark)
    }
    var shown by remember { mutableStateOf(wanted) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(0f) }
    // New colours fade in over a picture of the old ones. Changing the colours themselves bit by bit
    // would draw the whole screen anew for every step, which a simple phone can't do smoothly.
    LaunchedEffect(wanted) {
        if (wanted === shown) return@LaunchedEffect
        val picture = window?.let { pictureOf(it) }
        fade.snapTo(1f)
        before = picture
        shown = wanted
        fade.animateTo(0f, tween(450))
        before = null
    }
    LaunchedEffect(shown) { onDark(shown.dark) }
    Box {
        MaterialTheme(colorScheme = shown.colours, content = content)
        before?.let { picture -> Canvas(Modifier.fillMaxSize()) { drawImage(picture, alpha = fade.value) } }
    }
}

/** What [window] shows right now, or null when that can't be had quickly. */
private suspend fun pictureOf(window: Window): ImageBitmap? {
    val view = window.peekDecorView()?.takeIf { it.width > 0 && it.height > 0 } ?: return null
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    return withTimeoutOrNull(250) {
        suspendCancellableCoroutine { done ->
            try {
                PixelCopy.request(window, picture, { result ->
                    done.resume(if (result == PixelCopy.SUCCESS) picture.asImageBitmap() else null)
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                done.resume(null) // The window isn't on screen.
            }
        }
    }
}
