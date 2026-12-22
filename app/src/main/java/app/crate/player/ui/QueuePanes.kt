package app.crate.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.playback.QueueEntry
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LINE_HEIGHT = 44.dp

/** Which part of the queue is showing: the upcoming songs, or above those the ones already played. */
class Panes(private val scope: CoroutineScope, density: Float) {
    /** Which one is showing, or on its way. */
    var onPlayed by mutableStateOf(false)
        private set

    /** 0 is the upcoming songs, 1 the played ones. Goes a little past those when it springs. */
    private val moving = Animatable(0f)
    val place: Float get() = moving.value
    val playedInSight by derivedStateOf { moving.value > 0f }
    val nextInSight by derivedStateOf { moving.value < 1f }

    /** How far apart the two are. */
    var distance = 1f

    // How far the finger pulled past the end of the list.
    private var pulled = 0f
    private val enough = 100 * density
    private val flung = 14 * density

    /** Takes a movement at the end of the list, if the other pane is on that side or it is already being pulled. */
    fun pull(amount: Float): Boolean {
        val side = if (onPlayed) -1 else 1
        if (pulled == 0f && amount * side <= 0) return false
        pulled = if ((pulled + amount) * side > 0) pulled + amount else 0f
        val rest = if (onPlayed) 1f else 0f
        // At once, because several moves can arrive before the next frame.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { moving.snapTo((rest + pulled * GIVE / distance).coerceIn(0f, 1f)) }
        return true
    }

    fun isPulled() = pulled != 0f

    fun letGo(velocity: Float) {
        val far = abs(pulled) > enough
        val fast = abs(pulled) > flung && abs(velocity) > FLING
        val back = abs(velocity) > FLING && velocity.sign != pulled.sign
        val switch = (far || fast) && !back
        pulled = 0f
        show(onPlayed != switch, velocity * GIVE)
    }

    fun show(played: Boolean, velocity: Float = 0f) {
        onPlayed = played
        scope.launch { moving.animateTo(if (played) 1f else 0f, settling, velocity / distance) }
    }

    /** Without an animation, for when it can't be seen anyway. */
    fun reset() {
        onPlayed = false
        pulled = 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) { moving.snapTo(0f) }
    }

    private companion object {
        /** Follows the finger only this much, so that it feels like stretching something. */
        const val GIVE = 0.5f
    }
}

@Composable
fun rememberPanes(): Panes {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    return remember { Panes(scope, density) }
}

/**
 * [next] with the songs that were [played] in a pane above it, and a line between them that stays in sight
 * from both. Pulling a list past its end leads to the other one.
 */
@Composable
fun QueuePanes(
    panes: Panes,
    played: List<QueueEntry>,
    upcoming: Int,
    /** Whether the user can see any of this. */
    active: Boolean,
    onPlayAgain: (QueueEntry) -> Unit,
    modifier: Modifier = Modifier,
    next: @Composable () -> Unit,
) {
    if (played.isEmpty()) {
        LaunchedEffect(Unit) { panes.reset() }
        Box(modifier) { next() }
        return
    }
    BackHandler(enabled = active && panes.onPlayed) { panes.show(played = false) }
    // The rows are made ahead of the first pull, but not while the screen itself is still coming in.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(600)
        ready = true
    }
    val pulls = remember(panes) { PullsPanes(panes) }
    Layout(
        contents = listOf(
            {
                if (ready || panes.playedInSight) {
                    PlayedList(played, panes, onPlayAgain, if (panes.playedInSight) Modifier else Modifier.clearAndSetSemantics {})
                }
            },
            { PaneLine(panes, played.size, upcoming) },
            { Box(if (panes.nextInSight) Modifier else Modifier.clearAndSetSemantics {}) { next() } },
        ),
        modifier
            .clipToBounds()
            // The line and the headings can be pulled as well as the lists.
            .draggable(rememberDraggableState { panes.pull(it) }, Orientation.Vertical, onDragStopped = { if (panes.isPulled()) panes.letGo(it) })
            .nestedScroll(pulls),
    ) { (above, line, below), constraints ->
        val width = constraints.maxWidth
        val lineHeight = LINE_HEIGHT.roundToPx()
        val distance = (constraints.maxHeight - lineHeight).coerceAtLeast(1)
        panes.distance = distance.toFloat()
        val pane = Constraints.fixed(width, distance)
        val abovePane = above.map { it.measure(pane) }
        val between = line.map { it.measure(Constraints.fixed(width, lineHeight)) }
        val belowPane = below.map { it.measure(pane) }
        layout(width, constraints.maxHeight) {
            // Looked up while drawing, so that moving doesn't measure anything again.
            fun shift(): Float = ((panes.place - 1) * distance).roundToInt().toFloat()
            abovePane.forEach { it.placeWithLayer(0, 0) { translationY = shift() } }
            between.forEach { it.placeWithLayer(0, distance) { translationY = shift() } }
            belowPane.forEach { it.placeWithLayer(0, distance + lineHeight) { translationY = shift() } }
        }
    }
}

private class PullsPanes(private val panes: Panes) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Once the panes are being pulled, the way back belongs to them as well.
        if (!panes.isPulled() || source != NestedScrollSource.UserInput) return Offset.Zero
        panes.pull(available.y)
        return Offset(0f, available.y)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && panes.pull(available.y)) Offset(0f, available.y) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!panes.isPulled()) return Velocity.Zero
        panes.letGo(available.y)
        return available
    }
}

/** Says what is on the other side. A tap leads there too. */
@Composable
private fun PaneLine(panes: Panes, played: Int, upcoming: Int) {
    val name = if (panes.onPlayed) "Up next ($upcoming)" else "Played ($played)"
    Row(
        Modifier
            .fillMaxSize()
            .clickable(role = Role.Button) { panes.show(!panes.onPlayed) }
            .semantics { contentDescription = name }
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colour = MaterialTheme.colorScheme.primary
        HorizontalDivider(Modifier.weight(1f), color = colour.copy(alpha = 0.35f))
        Box(contentAlignment = Alignment.Center) {
            LineLabel("Played ($played)", up = true, Modifier.graphicsLayer { alpha = (1 - 2 * panes.place).coerceIn(0f, 1f) })
            LineLabel("Up next ($upcoming)", up = false, Modifier.graphicsLayer { alpha = (2 * panes.place - 1).coerceIn(0f, 1f) })
        }
        HorizontalDivider(Modifier.weight(1f), color = colour.copy(alpha = 0.35f))
    }
}

@Composable
private fun LineLabel(text: String, up: Boolean, modifier: Modifier) = Row(
    modifier.clearAndSetSemantics {},
    Arrangement.spacedBy(4.dp),
    Alignment.CenterVertically,
) {
    val colour = MaterialTheme.colorScheme.primary
    Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(20.dp).rotate(if (up) -90f else 90f), colour)
    Text(text, color = colour, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}

/** Oldest first, so that the last one is right above the line. */
@Composable
private fun PlayedList(played: List<QueueEntry>, panes: Panes, onPlayAgain: (QueueEntry) -> Unit, modifier: Modifier) {
    val list = remember { LazyListState(firstVisibleItemIndex = played.lastIndex) }
    val sizeBefore = remember { intArrayOf(played.size) }
    SideEffect {
        // Stays at the last song, unless the user is looking further back.
        if (sizeBefore[0] != played.size && (!panes.playedInSight || !list.canScrollForward)) list.requestScrollToItem(played.lastIndex)
        sizeBefore[0] = played.size
    }
    LaunchedEffect(panes.playedInSight) { if (!panes.playedInSight) list.scrollToItem(played.lastIndex) }
    val fades = Modifier.fadedEdges(atEnd = false) { if (list.canScrollBackward) Float.MAX_VALUE else 0f }
    LazyColumn(
        modifier.fillMaxSize().then(fades),
        list,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        items(played, key = { it.id }) { entry ->
            ItemRow(
                title = entry.song.title,
                subtitle = artistAndLength(entry.song),
                Modifier.graphicsLayer { alpha = 0.6f },
                onClick = { onPlayAgain(entry) },
                leading = queueCover(entry),
            )
        }
    }
}
