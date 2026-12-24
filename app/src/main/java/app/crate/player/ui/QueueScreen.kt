package app.crate.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val QueueButtonsHeight = 56.dp

@Composable
fun QueueScreen(
    state: QueueState,
    queue: PlayQueue,
    announce: Announce,
    onOpenPlayer: () -> Unit,
    onSettings: (() -> Unit)?,
    /** Null when searching is done from another tab. */
    onSearch: (() -> Unit)?,
) {
    val current = state.current
    val panes = rememberPanes()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TabTitle("Queue", onSettings, onSearch)
        QueuePanes(panes, state.played, state.next.size, active = true, playsAgain(queue, panes), Modifier.weight(1f)) {
            QueueList(state, queue, announce) {
                if (current == null) {
                    item(key = "empty") {
                        Text(
                            if (state.played.isEmpty()) {
                                "Nothing here yet. Open a folder and tap Shuffle or Play, or add songs with the button next to them."
                            } else {
                                "That was the last song. Pull down to play one again, or open a folder for something else."
                            },
                            Modifier.padding(20.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    item(key = "playing now") { SectionTitle(if (state.stopped) "Carry on with" else "Playing now") }
                    item(key = "current") {
                        key(current.id) { CurrentRow(state, current, queue, announce, onOpenPlayer) }
                    }
                    if (state.next.isNotEmpty()) item(key = "next") { SectionTitle("Next songs (${state.next.size})") }
                }
            }
        }
        // The same buttons as on now playing.
        Row(
            Modifier.centred(480.dp).fillMaxWidth().height(QueueButtonsHeight).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShuffleButton(state, queue, announce)
            ConsumeButton(state, queue)
            RepeatButton(state, queue)
            ModeButton(R.drawable.ic_clear, "Clear", on = false, spoken = null) {
                if (state.entries.isNotEmpty() || state.played.isNotEmpty()) announce("Cleared the queue", queue.clear())
            }
        }
    }
}

/**
 * The queue inside now playing, straight on its background. The song that is playing and the modes are
 * already on screen there.
 */
@Composable
fun QueuePanel(state: QueueState, queue: PlayQueue, sheet: Sheet, announce: Announce, modifier: Modifier = Modifier) {
    val panes = rememberPanes()
    // Opens at the upcoming songs every time.
    LaunchedEffect(sheet.visible) { if (!sheet.visible) panes.reset() }
    QueuePanes(panes, state.played, state.next.size, active = sheet.isOpen, playsAgain(queue, panes), modifier.fillMaxSize()) {
        Column {
            Row {
                Box(Modifier.weight(1f).alignByBaseline()) { SectionTitle("Next songs (${state.next.size})") }
                TextButton({ announce("Cleared the queue", queue.clear()) }, Modifier.padding(end = 8.dp).alignByBaseline()) { Text("Clear") }
            }
            QueueList(state, queue, announce, Modifier.weight(1f), sheet) {
                if (state.next.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "Nothing after this song.",
                            Modifier.padding(20.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun playsAgain(queue: PlayQueue, panes: Panes) = { entry: QueueEntry ->
    queue.playAgain(entry.id)
    panes.show(played = false)
}

/** The upcoming songs, below whatever [above] puts there. */
@Composable
private fun QueueList(
    state: QueueState,
    queue: PlayQueue,
    announce: Announce,
    modifier: Modifier = Modifier,
    panel: Sheet? = null,
    above: LazyListScope.() -> Unit,
) {
    // While a song is being dragged the screen shows its own order. The queue changes on letting go.
    var dragOrder by remember { mutableStateOf<List<QueueEntry>?>(null) }
    // The song that was playing can end during a drag, so only what is still upcoming is shown.
    val next = dragOrder?.filter { it in state.next } ?: state.next
    val list = rememberLazyListState()
    // A list holds on to the song at its top. At the very start it should show what comes first instead.
    val first = next.firstOrNull()?.id
    val firstBefore = remember { arrayOf(first) }
    SideEffect {
        if (firstBefore[0] != first && !list.canScrollBackward) list.requestScrollToItem(0)
        firstBefore[0] = first
    }
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val order = next.toMutableList()
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            order.add(toIndex, order.removeAt(fromIndex))
            dragOrder = order
        }
    }

    // Opens at the next song every time.
    if (panel != null) LaunchedEffect(panel.visible) { if (!panel.visible) list.scrollToItem(0) }

    fun drop(entry: QueueEntry) {
        val order = dragOrder?.filter { it in state.next }.orEmpty()
        if (entry in order) queue.moveAfter(entry.id, order.getOrNull(order.indexOf(entry) - 1)?.id)
        dragOrder = null
    }
    val edges = Modifier.fadedEdges {
        if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat()
    }
    fun LazyListScope.rows(entries: List<QueueEntry>) =
        items(entries, key = { it.id }, contentType = { "song" }) { entry ->
            ReorderableItem(reorder, entry.id) {
                SwipeRow(right = removeAction { remove(entry, queue, announce) }, left = removeAction { remove(entry, queue, announce) }) {
                    ItemRow(
                        title = entry.song.title,
                        subtitle = artistAndLength(entry.song),
                        onClick = { queue.jumpTo(entry.id) },
                        leading = queueCover(entry),
                    ) {
                        SymbolButton(R.drawable.ic_close, "Remove ${entry.song.title}") { remove(entry, queue, announce) }
                        IconButton(
                            onClick = {},
                            Modifier.draggableHandle(onDragStopped = { drop(entry) }),
                        ) { Icon(painterResource(R.drawable.ic_drag), "Drag ${entry.song.title}") }
                    }
                }
            }
        }

    // What the user chose comes first, wherever a song was dragged to.
    val chosen = next.indexOfLast { it.id !in state.autoplayed } + 1
    LazyColumn(modifier.fillMaxSize().then(edges), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        above()
        rows(next.take(chosen))
        if (chosen < next.size) item(key = "autoplay") { SectionTitle("Autoplay, songs that sound similar") }
        rows(next.drop(chosen))
    }
}

@Composable
private fun CurrentRow(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    announce: Announce,
    onOpenPlayer: () -> Unit,
) {
    SwipeRow(right = removeAction { remove(current, queue, announce) }, left = removeAction { remove(current, queue, announce) }) {
        ItemRow(
            title = current.song.title,
            subtitle = artistAndLength(current.song),
            highlighted = true,
            onClick = onOpenPlayer,
            leading = queueCover(current),
        ) {
            IconButton(queue::togglePlaying) {
                Icon(
                    painterResource(if (state.playing) R.drawable.ic_playing else R.drawable.ic_play),
                    if (state.playing) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.accentOnSoft,
                )
            }
        }
    }
}

/** Null when the user wants plain text rows. */
@Composable
fun queueCover(entry: QueueEntry): (@Composable () -> Unit)? =
    if (LocalDetails.current.queueCovers) ({ Cover(entry.song.cover, 44.dp) }) else null

private fun remove(entry: QueueEntry, queue: PlayQueue, announce: Announce) =
    announce("Removed ${entry.song.title}", queue.remove(entry.id))

private fun removeAction(remove: () -> Unit) = SwipeAction("Remove", R.drawable.ic_close, takesRowAway = true, remove)
