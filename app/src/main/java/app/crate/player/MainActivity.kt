package app.crate.player

import android.app.UiModeManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.crate.player.settings.Mode
import app.crate.player.ui.CrateScreen
import app.crate.player.ui.CrateTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CrateApp
        setContent {
            val appearance by app.settings.appearance.collectAsState()
            LaunchedEffect(appearance.mode) { tellPhone(appearance.mode) }
            CrateTheme(appearance, onDark = ::colourSystemBars) {
                CrateScreen(app.library, app.playlists, app.playlistFiles, app.queue, app.covers, app.settings, app.updates)
            }
        }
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
