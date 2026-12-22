package app.crate.player.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Album
import app.crate.player.library.Folder
import app.crate.player.library.Recent
import app.crate.player.library.ScanState
import app.crate.player.library.sharedFolder
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState

@Composable
fun HomeScreen(
    top: Folder,
    pinned: List<Folder>,
    recent: Recent,
    state: QueueState,
    queue: PlayQueue,
    scan: ScanState,
    actions: SongActions,
    pins: Pins,
    onOpen: (Folder) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenPlayer: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val columns = LocalArrangement.current.columns
    // An even number where two are next to each other.
    val recentSongs = remember(recent, columns) { if (columns == 1) recent.songs.take(5) else recent.songs }
    TabTitle("Home", onSettings, onSearch)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (scan is ScanState.Reading || top.songCount == 0) {
            item(key = "scan") {
                Column(Modifier.padding(horizontal = 16.dp)) { ScanProgress(scan, showLooking = top.songCount == 0) }
                if (top.songCount == 0 && scan == ScanState.Idle) NoMusic()
            }
        }
        state.current?.let { current ->
            item(key = "carry on") {
                Column(Modifier.animateItem()) {
                    SectionTitle("Carry on listening")
                    CarryOn(state, current, top, queue, onOpenPlayer)
                }
            }
        }
        if (top.songCount > 0) {
            item(key = "shuffle all") {
                Row(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    val label = if (top.songCount == 1) "Shuffle all" else "Shuffle all ${songs(top.songCount)}"
                    BigButton(label, R.drawable.ic_shuffle, joined(start = true, end = true)) { actions.shuffle(top.allSongs) }
                }
            }
            item(key = "pinned") { Box(Modifier.animateItem()) { SectionTitle("Pinned folders") } }
            if (pinned.isEmpty()) {
                item(key = "no pins") {
                    Text(
                        "Swipe a folder to the left to pin it here, or use its three dots.",
                        Modifier.animateItem().padding(horizontal = 20.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            rows(columns, pinned, { "pinned ${it.path}" }, "folder") { _, folder ->
                PinnedFolder(folder, Modifier.animateItem(), actions, pins) { onOpen(folder) }
            }
            if (recent.songs.isNotEmpty()) {
                item(key = "songs") { Box(Modifier.animateItem()) { SectionTitle("Recently added songs") } }
                rows(columns, recentSongs, { "song ${it.path}" }, "song") { index, song ->
                    SongRow(
                        song,
                        listOfNotNull(song.artist, whenAdded(song.added)).joinToString(", "),
                        song.path == state.current?.song?.path,
                        actions,
                        { actions.play(recentSongs, index) },
                        Modifier.animateItem(),
                    )
                }
            }
            if (recent.albums.isNotEmpty()) {
                item(key = "albums") {
                    Column(Modifier.animateItem()) {
                        SectionTitle("Recently added albums")
                        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                            items(recent.albums, key = { it.key }) { album ->
                                AlbumTile(album, album.artist.orEmpty()) { onOpenAlbum(album) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The queue as it was left, with one button to go on. */
@Composable
private fun CarryOn(state: QueueState, current: QueueEntry, top: Folder, queue: PlayQueue, onOpenPlayer: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val from = remember(state.entries, top) {
        sharedFolder(state.entries.map { it.song })?.let(top::pathTo)?.last()?.name
    }
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colours.primaryContainer)
            .clickable(onClickLabel = "Show this song", onClick = onOpenPlayer)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(current.song, Modifier.weight(1f), label = "song") { song ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(song.cover, 60.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        color = colours.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        queueLine(state, from),
                        color = colours.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        BouncyButton(Modifier.size(52.dp).background(colours.primary, RoundedCornerShape(16.dp)), onClick = queue::togglePlaying) {
            PlayPauseIcon(state.playing, tint = colours.onPrimary)
        }
    }
}

@Composable
private fun PinnedFolder(folder: Folder, modifier: Modifier, actions: SongActions, pins: Pins, onOpen: () -> Unit) = SwipeRow(
    modifier,
    right = SwipeAction("Add to queue", R.drawable.ic_queue_add) { actions.add(folder.allSongs) },
    left = SwipeAction("Unpin", R.drawable.ic_unpin, takesRowAway = true) { pins.toggle(folder) },
) {
    ItemRow(folder.name, songs(folder.songCount), onClick = onOpen, leading = { IconTile(R.drawable.ic_folder_filled) }) {
        SymbolButton(R.drawable.ic_shuffle, "Shuffle ${folder.name}") { actions.shuffle(folder.allSongs) }
        SymbolButton(R.drawable.ic_play, "Play ${folder.name}") { actions.play(folder.allSongs) }
    }
}
