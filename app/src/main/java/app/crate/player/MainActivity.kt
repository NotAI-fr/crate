package app.crate.player

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colours =
                if (isSystemInDarkTheme()) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            MaterialTheme(colorScheme = colours) {
                Surface(Modifier.fillMaxSize()) { TestScreen() }
            }
        }
    }
}

@Composable
private fun TestScreen() {
    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("It works", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Test version ${BuildConfig.VERSION_NAME} on ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            style = MaterialTheme.typography.bodyMedium,
        )
        WallpaperCheck()
        MusicCheck()
    }
}

@Composable
private fun Check(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun WallpaperCheck() = Check("1. Wallpaper colours") {
    val colours = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(colours.primary, colours.secondary, colours.tertiary, colours.primaryContainer).forEach {
            Box(Modifier.weight(1f).height(48.dp).background(it, RoundedCornerShape(12.dp)))
        }
    }
    Text("Change your wallpaper to one with very different colours, then come back. Do these four colours change?")
}

@Composable
private fun MusicCheck() = Check("2. Music and lyrics files") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    var scanning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ScanResult?>(null) }
    val askForAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = Environment.isExternalStorageManager()
    }

    if (!allowed) {
        Text(
            "To find lyrics files, Android needs you to allow access to all files. This test only counts " +
                "files by name. It changes nothing, and the app has no internet access.",
        )
        Button(onClick = {
            askForAccess.launch(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    "package:${context.packageName}".toUri(),
                ),
            )
        }) { Text("Allow access") }
    } else {
        Button(
            enabled = !scanning,
            onClick = {
                scope.launch {
                    scanning = true
                    result = withContext(Dispatchers.IO) { scanForMusic(storageRoots(context)) }
                    scanning = false
                }
            },
        ) { Text(if (scanning) "Looking..." else "Look for music") }
        result?.let { ScanSummary(it) }
    }
}

@Composable
private fun ScanSummary(result: ScanResult) {
    val types = result.songsByType.entries.joinToString { "${it.value} ${it.key}" }
    Text("Songs: ${result.songs}" + if (types.isEmpty()) "" else " ($types)")
    Text("Lyrics files (.lrc): ${result.lyricsFiles}")
    Text("Songs with a matching lyrics file: ${result.songsWithLyrics}")
    Text("Time taken: ${result.millis / 1000.0} seconds")
    if (result.folders.isNotEmpty()) {
        Text("Folders with the most songs:", style = MaterialTheme.typography.titleSmall)
        result.folders.take(8).forEach {
            Text("${it.path}: ${it.songs}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The phone's own storage, plus the SD card if there is one. */
private fun storageRoots(context: Context): List<File> =
    context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { it.directory }
