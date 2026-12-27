package app.crate.player.ui

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.crate.player.R
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.settings.BarShape
import app.crate.player.settings.PlayerButton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.withSign
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

/** How the current song slides into view, and which one it pushes out. */
private class Arrival(from: Float, leaving: QueueEntry?) {
    val offset = Animatable(from)

    /** Kept here, because Consume has already taken it out of the queue. */
    var leaving by mutableStateOf(leaving)

    /** Which side the leaving song is on: -1 is left, 1 is right. */
    val leavingSide = -from.compareTo(0f)
}

/** What was on screen before the song changed. Only read when it does. */
private class Before {
    var shown: QueueEntry? = null
    var following: String? = null
    var preceding: String? = null

    /** Where the new song is by now, when a swipe brought it. */
    var carried: (() -> Float)? = null

    /** Changes the song once a swipe has slid all the way, or as soon as the next one starts. */
    var pending: (() -> Unit)? = null
}

/**
 * Shows something about the current song that can be swiped left for the next song and right for the
 * one before. The neighbours wait outside the edges, so nothing has to be made during the swipe, and
 * the song only changes once the slide is over, because that work would make it stutter. A change of
 * song by a button, or because the song ended, slides the same way.
 */
@Composable
fun SwipeThrough(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    modifier: Modifier = Modifier,
    /** Hears which song a swipe is bringing as soon as the finger lets go, or null when it won't come after all. */
    onComing: (QueueEntry?) -> Unit = {},
    content: @Composable (QueueEntry) -> Unit,
) {
    DisposableEffect(Unit) { onDispose { onComing(null) } }
    var width by remember { mutableFloatStateOf(0f) }
    val before = remember { Before() }
    val arrival = remember(current.id) {
        val from = before.carried?.let { Snapshot.withoutReadObservation(it) } ?: when {
            current.id == before.following -> width
            current.id == before.preceding -> -width
            else -> 0f
        }
        before.carried = null
        Arrival(from, before.shown.takeIf { from != 0f })
    }
    SideEffect {
        before.shown = current
        before.following = state.following?.id
        before.preceding = state.preceding?.id
    }
    LaunchedEffect(arrival) {
        if (arrival.offset.value != 0f) arrival.offset.animateTo(0f, settling)
    }
    LaunchedEffect(arrival) {
        // Also when a finger took over before the slide was done.
        snapshotFlow { arrival.offset.value == 0f && !arrival.offset.isRunning }.first { it }
        arrival.leaving = null
    }
    val scope = rememberCoroutineScope()
    val offset = arrival.offset
    // How far the finger went. The cover can be somewhere else, when it was still sliding.
    val finger = remember { mutableFloatStateOf(0f) }
    // The side that is coming into view: -1 is left.
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    // Within the empty margin nothing of the neighbour shows, such as during the bounce at the end.
    val side by remember(arrival, margin) {
        derivedStateOf { if (abs(offset.value) < margin) 0 else -offset.value.compareTo(0f) }
    }

    fun neighbour(side: Int): QueueEntry? {
        val leaving = arrival.leaving
        val entry = when {
            side == 0 -> null
            leaving != null && side == arrival.leavingSide -> leaving
            side > 0 -> state.following
            else -> state.preceding
        }
        // Repeating a queue of one song leads back to itself, which can't be shown twice.
        return entry?.takeIf { it.id != current.id }
    }

    Box(
        modifier
            .onSizeChanged { width = it.width.toFloat() }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { amount ->
                    finger.floatValue += amount
                    val moved = offset.value + amount
                    // Moves less when there is nothing on that side.
                    val target = if (neighbour(-moved.compareTo(0f)) == null) offset.value + amount * 0.3f else moved
                    // At once, because several moves can arrive before the next frame.
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(target.coerceIn(-width, width)) }
                },
                onDragStarted = {
                    finger.floatValue = 0f
                    before.pending?.invoke()
                },
                onDragStopped = { velocity ->
                    val moved = finger.floatValue
                    val direction = moved.compareTo(0f)
                    // What is on screen can be a moment behind the queue when swipes follow each other quickly.
                    val now = queue.state.value ?: state
                    val target = if (direction < 0) now.following else now.preceding
                    val fast = abs(velocity) > FLING && velocity * moved > 0
                    val back = abs(velocity) > FLING && velocity * moved < 0
                    val change = { if (direction < 0) queue.next() else queue.previousSong() }
                    val far = direction != 0 && (fast || !back && abs(moved) > width * 0.3f)
                    if (far && target != null && target.id != now.current?.id) {
                        val end = width.withSign(moved)
                        before.pending = {
                            before.pending = null
                            // Unless the song ended or a button changed it in the meantime.
                            if (queue.state.value?.current?.id == now.current?.id) {
                                before.carried = { offset.value - end }
                                change()
                            } else {
                                onComing(null)
                            }
                        }
                        onComing(target)
                        scope.launch {
                            offset.animateTo(end, sliding, velocity)
                            before.pending?.invoke()
                        }
                    } else {
                        if (far) change()
                        scope.launch { offset.animateTo(0f, settling) }
                    }
                },
            ),
    ) {
        val first = if (side == 0) 1 else side
        val places = listOfNotNull(current to 0, neighbour(first)?.let { it to first }, neighbour(-first)?.let { it to -first })
        // With two songs on repeat, the same one is on both sides. It shows where it is needed.
        for ((entry, place) in places.distinctBy { it.first.id }) {
            // The key lets a cover that slid in stay as it is when it becomes the current one.
            key(entry.id) {
                Box(
                    Modifier
                        .graphicsLayer { translationX = offset.value + place * size.width }
                        .then(if (place == 0) Modifier else Modifier.clearAndSetSemantics {}),
                ) { content(entry) }
            }
        }
    }
}

/** Ends without a bounce or a long tail, because the song changes right after. */
private val sliding = spring(stiffness = 350f, visibilityThreshold = 1f)

/** Overshoots by a hair, like the buttons. */
val settling = spring<Float>(dampingRatio = 0.75f, stiffness = 300f)
const val FLING = 900f

private val GRIP = 10.dp

/**
 * Material's slider ignores touches on its outermost edge, which is where the mark is at the start and
 * the end. This makes the slider reach further on both sides than what is drawn, and keeps Android
 * from taking a touch there for its back gesture.
 */
fun Modifier.graspable() = systemGestureExclusion().layout { measurable, constraints ->
    val extra = GRIP.roundToPx()
    val slider = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(constraints.maxWidth, slider.height) { slider.place(-extra, 0) }
}

/** Takes up the room that [graspable] added. The mark itself is drawn with the track. */
@Composable
fun GraspableThumb() = Spacer(Modifier.size(width = GRIP * 2, height = 24.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressBar(
    current: QueueEntry,
    playing: Boolean,
    queue: PlayQueue,
    /** The song a swipe is bringing. The bar already shows its start. */
    coming: QueueEntry? = null,
) {
    val length = (coming ?: current).song.durationMs
    var position by playedPosition(queue, current.id, everyMs = 250)
    // Where the finger is holding the bar. The song only jumps when it lets go.
    var held by remember(current.id) { mutableStateOf<Float?>(null) }
    val shown = held?.let { (it * length).toLong() } ?: if (coming != null) 0 else position
    val fraction = if (length > 0) (shown / length.toFloat()).coerceIn(0f, 1f) else 0f

    val slider = remember { SliderState(fraction) }
    SideEffect { slider.value = fraction }

    Column {
        Slider(
            state = slider,
            onValueChange = { held = it },
            modifier = Modifier.graspable().fillMaxWidth().height(40.dp).semantics {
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
            thumb = { GraspableThumb() },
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

/** Wavy up to where the song is, straight after that. The wave lies flat while paused, or when the user wants that. */
@Composable
fun Wave(fraction: Float, playing: Boolean) {
    val colours = MaterialTheme.colorScheme
    val wavy = LocalDetails.current.bar == BarShape.Wavy
    val played = colours.primary
    // Light soft colours would vanish on the lightened cover behind now playing.
    val rest = if (colours.surface.luminance() > 0.5f) played.copy(alpha = 0.24f) else colours.soft
    val height by animateFloatAsState(if (playing && wavy) 1f else 0f, label = "wave")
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

val PlayerButton.icon: Int
    get() = when (this) {
        PlayerButton.Shuffle -> R.drawable.ic_shuffle
        PlayerButton.Repeat -> R.drawable.ic_repeat
        PlayerButton.Consume -> R.drawable.ic_consume
        PlayerButton.Like -> R.drawable.ic_heart
        PlayerButton.Lyrics -> R.drawable.ic_lyrics
        PlayerButton.Queue -> R.drawable.ic_queue
        PlayerButton.Speaker -> R.drawable.ic_volume
    }
