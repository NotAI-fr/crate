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
import app.crate.player.library.Folder
import app.crate.player.library.ScanState
import app.crate.player.library.sharedFolder
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState

@Composable
fun HomeScreen(
    top: Folder,
    pinned: List<Folder>,
    new: List<Folder>,
    state: QueueState,
    queue: PlayQueue,
    scan: ScanState,
    actions: SongActions,
    pins: Pins,
    onOpen: (Folder) -> Unit,
    onOpenPlayer: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
            items(pinned, key = { "pinned ${it.path}" }, contentType = { "folder" }) { folder ->
                HomeFolder(
                    folder, songs(folder.songCount), Modifier.animateItem(), actions,
                    SwipeAction("Unpin", R.drawable.ic_unpin, takesRowAway = true) { pins.toggle(folder) },
                ) { onOpen(folder) }
            }
            if (new.isNotEmpty()) {
                item(key = "new") { Box(Modifier.animateItem()) { SectionTitle("New folders") } }
                items(new, key = { "new ${it.path}" }, contentType = { "folder" }) { folder ->
                    HomeFolder(
                        folder, "${songs(folder.songCount)}, ${whenAdded(folder.added)}", Modifier.animateItem(), actions,
                        SwipeAction("Pin to Home", R.drawable.ic_pin, takesRowAway = true) { pins.toggle(folder) },
                    ) { onOpen(folder) }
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
private fun HomeFolder(
    folder: Folder,
    subtitle: String,
    modifier: Modifier,
    actions: SongActions,
    left: SwipeAction,
    onOpen: () -> Unit,
) = SwipeRow(
    modifier,
    right = SwipeAction("Add to queue", R.drawable.ic_queue_add) { actions.add(folder.allSongs) },
    left = left,
) {
    ItemRow(folder.name, subtitle, onClick = onOpen, leading = { IconTile(R.drawable.ic_folder_filled) }) {
        SymbolButton(R.drawable.ic_shuffle, "Shuffle ${folder.name}") { actions.shuffle(folder.allSongs) }
        SymbolButton(R.drawable.ic_play, "Play ${folder.name}") { actions.play(folder.allSongs) }
    }
}
