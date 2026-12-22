package app.crate.player.ui

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Song
import app.crate.player.library.TagLibReader
import app.crate.player.library.isLyrics
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The three dots next to the title on now playing. Only for things without a button on the screen.
 * Album, artist and "Add to playlist" join once those exist.
 */
@Composable
fun SongMenu(state: QueueState, song: Song, bits: Int?, queue: PlayQueue, onOpenFolder: () -> Unit, onStop: () -> Unit) {
    var choosingTime by remember { mutableStateOf(false) }
    var showingDetails by remember { mutableStateOf(false) }
    MoreMenu("More for ${song.title}") {
        listOf(
            MenuEntry("Go to folder", R.drawable.ic_folder, onOpenFolder),
            MenuEntry(
                if (state.stopAfterThis) "Don't stop after this song" else "Stop after this song",
                R.drawable.ic_stop_after,
                queue::toggleStopAfterThis,
            ),
            MenuEntry(state.sleepAt?.let { "Sleep timer, ${minutesLeft(it)} min left" } ?: "Sleep timer", R.drawable.ic_sleep) {
                choosingTime = true
            },
            MenuEntry("Song details", R.drawable.ic_info) { showingDetails = true },
            MenuEntry("Stop", R.drawable.ic_stop, onStop),
        )
    }
    if (choosingTime) {
        SleepTimer(state.sleepAt != null, onChoose = queue::setSleepTimer) { choosingTime = false }
    }
    if (showingDetails) SongDetails(song, bits) { showingDetails = false }
}

private fun minutesLeft(end: Long) = ((end - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(1)

@Composable
private fun SleepTimer(running: Boolean, onChoose: (Int?) -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onClose) { Text("Cancel") } },
    title = { Text("Pause the music in") },
    text = {
        Column {
            val choices = listOf(15, 30, 45, 60, 90).map { "$it minutes" to it } +
                if (running) listOf("Turn the timer off" to null) else emptyList()
            for ((label, minutes) in choices) {
                Text(
                    label,
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onChoose(minutes)
                            onClose()
                        }
                        .padding(vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    },
)

@Composable
private fun SongDetails(song: Song, bits: Int?, onClose: () -> Unit) {
    val context = LocalContext.current
    val tags by produceState(emptyMap<String, List<String>>(), song.path) {
        value = withContext(Dispatchers.IO) { TagLibReader.tags(File(song.path)) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Close") } },
        title = { Text("Song details") },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    Detail("File", song.path)
                    Detail("Format", fileLine(song, bits))
                    Detail("Size", Formatter.formatFileSize(context, song.size))
                    if (song.durationMs > 0) Detail("Length", songLength(song.durationMs))
                    // Named as they are in the file, so they can be compared with a tag editor.
                    tags.filterKeys { !isLyrics(it) }.toSortedMap().forEach { (name, values) ->
                        Detail(name.lowercase().replaceFirstChar(Char::uppercase), values.joinToString(", "))
                    }
                }
            }
        },
    )
}

@Composable
private fun Detail(name: String, value: String) = Column {
    Text(name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
    Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
}
