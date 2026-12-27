package app.crate.player

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.RippleDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.crate.player.settings.Mode
import app.crate.player.ui.CrateScreen
import app.crate.player.ui.CrateTheme

class MainActivity : ComponentActivity() {
    /** Whether the user is going around the screen with keys, and so has to see where they are. */
    private var movingByKeys by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CrateApp
        setContent {
            val appearance by app.settings.appearance.collectAsState()
            LaunchedEffect(appearance.mode) { tellPhone(appearance.mode) }
            CrateTheme(appearance, onDark = ::colourSystemBars) {
                CompositionLocalProvider(LocalRippleConfiguration provides if (movingByKeys) RippleConfiguration() else noFocusMark) {
                    CrateScreen(app.library, app.playlists, app.playlistFiles, app.history, app.queue, app.covers, app.artistPictures, app.settings, app.updates, app.sounds, app.radio, app.equaliser)
                }
            }
        }
    }

    /**
     * Any key, also Enter after typing a name, makes Android give something on the screen the focus. Marked
     * as such, it would look like a tap on it never ended.
     */
    @SuppressLint("RestrictedApi") // Lint mistakes Android's own method for one that is private to its library.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && (event.keyCode == KeyEvent.KEYCODE_TAB || event.keyCode in arrows)) movingByKeys = true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        movingByKeys = false
        return super.dispatchTouchEvent(event)
    }

    /** Makes the time, battery and navigation buttons light or dark, whichever can be seen. */
    private fun colourSystemBars(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(style, style)
    }

    /** Android draws the first moment of opening the app by itself. This lets it start light or dark too. */
    private fun tellPhone(mode: Mode) {
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (mode) {
                Mode.Light -> UiModeManager.MODE_NIGHT_NO
                Mode.Dark -> UiModeManager.MODE_NIGHT_YES
                Mode.FollowPhone -> UiModeManager.MODE_NIGHT_AUTO
            },
        )
    }
}

private val arrows = KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT

/** Everything as usual, except that what has the focus looks like the rest. */
@Suppress("DEPRECATION") // Its replacement would have to be set on every button by itself.
private val noFocusMark = RippleConfiguration(
    rippleAlpha = RippleDefaults.RippleAlpha.run { RippleAlpha(draggedAlpha, focusedAlpha = 0f, hoveredAlpha, pressedAlpha) },
)
