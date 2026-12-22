package app.crate.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.withSign
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far the song is, looked up every so often while the app is on screen. */
@Composable
fun playedPosition(queue: PlayQueue, id: String, everyMs: Long): MutableLongState {
    val position = remember(id) { mutableLongStateOf(queue.positionMs) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(id, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position.longValue = queue.positionMs
                delay(everyMs)
            }
        }
    }
    return position
}

/**
 * Shows something about the current song that can be swiped left for the next song and right for the
 * one before. The neighbour slides along next to the finger.
 */
@Composable
fun SwipeThrough(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    modifier: Modifier = Modifier,
    content: @Composable (QueueEntry) -> Unit,
) {
    var width by remember { mutableFloatStateOf(0f) }
    // Where the new song starts sliding from after a swipe. A song that changed by itself just appears.
    val carried = remember { floatArrayOf(0f) }
    val offset = remember(current.id) { Animatable(carried[0]).also { carried[0] = 0f } }
    LaunchedEffect(offset) { if (offset.value != 0f) offset.animateTo(0f, settling) }
    val scope = rememberCoroutineScope()
    val side by remember(offset) { derivedStateOf { offset.value.compareTo(0f) } }

    fun neighbour(side: Int) = (if (side < 0) state.following else if (side > 0) state.preceding else null)
        // Repeating a queue of one song leads back to itself, which can't be shown twice.
        ?.takeIf { it.id != current.id }

    Box(
        modifier
            .onSizeChanged { width = it.width.toFloat() }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { amount ->
                    val moved = offset.value + amount
                    // Moves less when there is nothing on that side.
                    val target = if (neighbour(moved.compareTo(0f)) == null) offset.value + amount * 0.3f else moved
                    // At once, because several moves can arrive before the next frame.
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(target.coerceIn(-width, width)) }
                },
                onDragStopped = { velocity ->
                    val at = offset.value
                    val fast = abs(velocity) > FLING && velocity * at > 0
                    val back = abs(velocity) > FLING && velocity * at < 0
                    val direction = at.compareTo(0f)
                    if (direction != 0 && (fast || !back && abs(at) > width * if (neighbour(direction) == null) 0.1f else 0.3f)) {
                        if (neighbour(direction) != null) carried[0] = at - width.withSign(at)
                        if (direction < 0) queue.next() else queue.previousSong()
                    }
                    // Stays on the same song: slide back. A new song brings its own offset.
                    scope.launch { offset.animateTo(0f, settling) }
                },
            ),
    ) {
        for ((entry, place) in listOfNotNull(current to 0, neighbour(side)?.let { it to -side })) {
            // The key lets a cover that slid in stay as it is when it becomes the current one.
            key(entry.id) {
                Box(Modifier.graphicsLayer { translationX = offset.value + place * size.width }) { content(entry) }
            }
        }
    }
}

private val settling = spring<Float>(stiffness = Spring.StiffnessMediumLow)
const val FLING = 900f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressBar(current: QueueEntry, playing: Boolean, queue: PlayQueue) {
    val length = current.song.durationMs
    var position by playedPosition(queue, current.id, everyMs = 250)
    // Where the finger is holding the bar. The song only jumps when it lets go.
    var held by remember(current.id) { mutableStateOf<Float?>(null) }
    val shown = held?.let { (it * length).toLong() } ?: position
    val fraction = if (length > 0) (shown / length.toFloat()).coerceIn(0f, 1f) else 0f

    val slider = remember { SliderState(fraction) }
    SideEffect { slider.value = fraction }

    Column {
        Slider(
            state = slider,
            onValueChange = { held = it },
            modifier = Modifier.fillMaxWidth().height(40.dp).semantics {
                contentDescription = "Position in the song"
                stateDescription = "${songLength(shown)} of ${songLength(length)}"
            },
            enabled = length > 0,
            onValueChangeFinished = {
                held?.let {
                    position = (it * length).toLong()
                    queue.seekTo(position)
                }
                held = null
            },
            // The mark is drawn with the wave, so both always meet.
            thumb = { Spacer(Modifier.size(width = 4.dp, height = 24.dp)) },
            track = { Wave(it.value, playing) },
        )
        Row(Modifier.fillMaxWidth()) {
            val colour = MaterialTheme.colorScheme.onSurfaceVariant
            Text(songLength(shown), color = colour, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            if (length > 0) Text(songLength(length), color = colour, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Wavy up to where the song is, straight after that. The wave lies flat while paused. */
@Composable
private fun Wave(fraction: Float, playing: Boolean) {
    val played = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.soft
    val height by animateFloatAsState(if (playing) 1f else 0f, label = "wave")
    val path = remember { Path() }
    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
        val line = 4.dp.toPx()
        val middle = size.height / 2
        val mark = line / 2 + (size.width - line) * fraction
        drawLine(rest, Offset(mark, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)

        val wave = 28.dp.toPx()
        val rise = 3.5.dp.toPx() * height
        path.rewind()
        path.moveTo(line / 2, middle)
        var x = line / 2
        while (x < mark) {
            x = (x + 2.dp.toPx()).coerceAtMost(mark)
            path.lineTo(x, middle - rise * sin((x - line / 2) / wave * 2 * PI.toFloat()))
        }
        drawPath(path, played, style = Stroke(line, cap = StrokeCap.Round))
        drawRoundRect(played, Offset(mark - line / 2, 0f), Size(line, size.height), CornerRadius(line / 2))
    }
}
