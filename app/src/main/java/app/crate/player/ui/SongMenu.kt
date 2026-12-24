package app.crate.player.ui

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import app.crate.player.settings.PlayerButton
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the song that is playing leads. No album or artist when its tags don't name them. */
class SongLinks(val folder: () -> Unit, val album: (() -> Unit)?, val artist: (() -> Unit)?)

private enum class Page { Menu, SleepTimer, Details }

/**
 * The three dots next to the title on now playing. Only for things without a button on the screen, also when
 * the user hid that button.
 */
@Composable
fun SongMenu(
    state: QueueState,
    song: Song,
    bits: Int?,
    queue: PlayQueue,
    links: SongLinks,
    onRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onFullScreen: (() -> Unit)?,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    /** What a button does, for the ones that the user took off the screen. */
    entryFor: (PlayerButton) -> MenuEntry,
) {
    var page by remember { mutableStateOf<Page?>(null) }
    SymbolButton(R.drawable.ic_more, "More for ${song.title}", modifier) { page = Page.Menu }
    if (page == null) return
    val hidden = LocalDetails.current.hiddenButtons
    BottomSheet({ page = null }, header = { SongHeader(song) }) { close ->
        Column(Modifier.animateContentSize()) {
            when (page) {
                Page.Menu -> {
                    onFullScreen?.let { SheetRow("Full screen", R.drawable.ic_full_screen) { close(it) } }
                    for (button in PlayerButton.entries.filter { it in hidden }) {
                        val entry = entryFor(button)
                        SheetRow(entry.label, entry.icon, entry.chosen) { close(entry.action) }
                    }
                    SheetRow("Start radio", R.drawable.ic_radio) { close(onRadio) }
                    SheetRow("Add to playlist", R.drawable.ic_playlist_add) { close(onAddToPlaylist) }
                    SheetRow("Go to folder", R.drawable.ic_folder) { close(links.folder) }
                    links.album?.let { SheetRow("Go to album", R.drawable.ic_album) { close(it) } }
                    links.artist?.let { SheetRow("Go to artist", R.drawable.ic_artist) { close(it) } }
                    SheetRow("Stop after this song", R.drawable.ic_stop_after, state.stopAfterThis) {
                        close(queue::toggleStopAfterThis)
                    }
                    SheetRow(
                        state.sleepAt?.let { "Sleep timer, ${minutesLeft(it)} min left" } ?: "Sleep timer",
                        R.drawable.ic_sleep,
                    ) { page = Page.SleepTimer }
                    SheetRow("Song details", R.drawable.ic_info) { page = Page.Details }
                    SheetRow("Stop", R.drawable.ic_stop) { close(onStop) }
                }
                Page.SleepTimer -> {
                    SectionTitle("Pause the music in")
                    for (minutes in listOf(15, 30, 45, 60, 90)) {
                        SheetRow("$minutes minutes", icon = null) { close { queue.setSleepTimer(minutes) } }
                    }
                    if (state.sleepAt != null) {
                        SheetRow("Turn the timer off", icon = null) { close { queue.setSleepTimer(null) } }
                    }
                }
                Page.Details -> SongDetails(song, bits)
                null -> Unit
            }
        }
    }
}

private fun minutesLeft(end: Long) = ((end - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(1)

@Composable
private fun SongDetails(song: Song, bits: Int?) {
    val context = LocalContext.current
    val tags by produceState(emptyMap<String, List<String>>(), song.path) {
        value = withContext(Dispatchers.IO) { TagLibReader.tags(File(song.path)) }
    }
    SelectionContainer {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
        ) {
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
}

@Composable
private fun Detail(name: String, value: String) = Column {
    Text(name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
    Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
}
