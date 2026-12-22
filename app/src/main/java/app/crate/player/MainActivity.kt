package app.crate.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.crate.player.ui.CrateScreen
import app.crate.player.ui.CrateTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CrateApp
        setContent {
            CrateTheme { CrateScreen(app.library, app.queue, app.covers) }
        }
    }
}
