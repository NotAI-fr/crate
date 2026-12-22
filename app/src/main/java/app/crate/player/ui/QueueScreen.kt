package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.playback.Repeat
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

val QueueButtonsHeight = 72.dp

@Composable
fun QueueScreen(state: QueueState, queue: PlayQueue, announce: Announce, onOpenPlayer: () -> Unit) {
    // While a song is being dragged the screen shows its own order. The queue changes on letting go.
    var dragOrder by remember { mutableStateOf<List<QueueEntry>?>(null) }
    // The song that was playing can end during a drag, so only what is still upcoming is shown.
    val next = dragOrder?.filter { it in state.next } ?: state.next
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val order = next.toMutableList()
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            order.add(toIndex, order.removeAt(fromIndex))
            dragOrder = order
        }
    }

    fun remove(entry: QueueEntry) = announce("Removed ${entry.song.title}", queue.remove(entry.id))

    fun drop(entry: QueueEntry) {
        val order = dragOrder?.filter { it in state.next }.orEmpty()
        if (entry in order) queue.moveAfter(entry.id, order.getOrNull(order.indexOf(entry) - 1)?.id)
        dragOrder = null
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Queue",
            Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
            val current = state.current
            if (current == null) {
                item(key = "empty") {
                    Text(
                        "Nothing here yet. Open a folder and tap Shuffle or Play, or add songs with the button next to them.",
                        Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item(key = "playing now") { SectionTitle("Playing now") }
                item(key = "current") {
                    SwipeRow(right = removeAction { remove(current) }, left = removeAction { remove(current) }) {
                        ItemRow(
                            title = current.song.title,
                            subtitle = artistAndLength(current.song),
                            highlighted = true,
                            onClick = onOpenPlayer,
                            leading = { Cover(current.song.cover, 44.dp) },
                        ) {
                            IconButton(queue::togglePlaying) {
                                Icon(
                                    painterResource(if (state.playing) R.drawable.ic_playing else R.drawable.ic_play),
                                    if (state.playing) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                if (next.isNotEmpty()) item(key = "next") { SectionTitle("Next songs (${next.size})") }
                items(next, key = { it.id }, contentType = { "song" }) { entry ->
                    ReorderableItem(reorder, entry.id) {
                        SwipeRow(right = removeAction { remove(entry) }, left = removeAction { remove(entry) }) {
                            ItemRow(
                                title = entry.song.title,
                                subtitle = artistAndLength(entry.song),
                                onClick = { queue.jumpTo(entry.id) },
                                leading = { Cover(entry.song.cover, 44.dp) },
                            ) {
                                SymbolButton(R.drawable.ic_close, "Remove ${entry.song.title}") { remove(entry) }
                                IconButton(
                                    onClick = {},
                                    Modifier.draggableHandle(onDragStopped = { drop(entry) }),
                                ) { Icon(painterResource(R.drawable.ic_drag), "Drag ${entry.song.title}") }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(QueueButtonsHeight)
                .background(MaterialTheme.colorScheme.bar)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Mode("Shuffle", R.drawable.ic_shuffle, state.shuffled, queue::shuffleUpcoming)
            Mode("Consume", R.drawable.ic_consume, state.consume, queue::toggleConsume)
            Mode(
                label = when (state.repeat) {
                    Repeat.Off -> "Repeat"
                    Repeat.All -> "Repeat all"
                    Repeat.One -> "Repeat one"
                },
                icon = if (state.repeat == Repeat.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                on = state.repeat != Repeat.Off,
                onClick = queue::cycleRepeat,
            )
            Mode("Clear", R.drawable.ic_clear, on = false) {
                if (state.entries.isNotEmpty()) announce("Cleared the queue", queue.clear())
            }
        }
    }
}

private fun removeAction(remove: () -> Unit) = SwipeAction("Remove", R.drawable.ic_close, remove)

@Composable
private fun RowScope.Mode(label: String, @DrawableRes icon: Int, on: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Column(
        Modifier
            .weight(1f)
            .height(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(if (on) Modifier.background(colours.primaryContainer) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val content = if (on) colours.onPrimaryContainer else colours.onSurface
        Symbol(icon, Modifier.size(22.dp), content)
        Text(label, color = content, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
