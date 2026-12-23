package app.crate.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.crate.player.library.Lyrics
import app.crate.player.playback.PlayQueue
import app.crate.player.settings.Glide
import app.crate.player.settings.LyricsPosition
import app.crate.player.settings.LyricsSize
import kotlinx.coroutines.delay

/** Large lyrics that follow the song. A tap anywhere calls [onClose]. */
@Composable
fun LyricsView(
    songId: String,
    loaded: Boolean,
    lyrics: Lyrics?,
    queue: PlayQueue,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
) {
    Box(
        modifier.fillMaxSize().clickable(
            interactionSource = null,
            indication = null,
            onClickLabel = "Show the cover",
            onClick = onClose,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (lyrics != null) {
            key(songId) { Lines(lyrics, queue, onClose) }
        } else if (loaded) {
            Text(
                "No lyrics for this song",
                Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Lines(lyrics: Lyrics, queue: PlayQueue, onTap: () -> Unit) {
    val details = LocalDetails.current
    val centred = details.lyricsPosition == LyricsPosition.Centre
    val textStyle = MaterialTheme.typography.headlineSmall.copy(
        fontSize = details.lyricsSize.sp.sp,
        lineHeight = (details.lyricsSize.sp * 1.3f).sp,
        textAlign = if (centred) TextAlign.Center else TextAlign.Start,
    )
    var line by remember { mutableIntStateOf(if (lyrics.synced) lyrics.lineAt(queue.positionMs) else -1) }
    val owner = LocalLifecycleOwner.current
    if (lyrics.synced) {
        LaunchedEffect(lyrics, owner) {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val now = queue.positionMs
                    line = lyrics.lineAt(now)
                    // Wakes up right when the next line starts, and often enough to notice a jump.
                    val untilNext = lyrics.lines.getOrNull(line + 1)?.let { it.startMs - now } ?: LOOK_MS
                    delay(untilNext.coerceIn(10, LOOK_MS))
                }
            }
        }
    }

    if (details.keepScreenOn) KeepScreenOn()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The current line rests a third of the way down, with what comes next below it.
        val restingPlace = maxHeight * 0.3f
        val restingPx = with(LocalDensity.current) { restingPlace.roundToPx() }
        val list = rememberLazyListState(line.coerceAtLeast(0), if (line > 0) -restingPx else 0)
        val dragged by list.interactionSource.collectIsDraggedAsState()
        // Scrolling by hand is for reading ahead, so following waits a while after it.
        var reading by remember { mutableStateOf(false) }
        LaunchedEffect(dragged) {
            if (dragged) {
                reading = true
            } else if (reading) {
                delay(READING_MS)
                reading = false
            }
        }
        val glide = glide<Float>(details.glide, lyrics, line)
        LaunchedEffect(line, reading) {
            if (!lyrics.synced || reading) return@LaunchedEffect
            val target = list.layoutInfo.visibleItemsInfo.find { it.index == line }
            if (target != null) {
                list.animateScrollBy((target.offset - restingPx).toFloat(), glide)
            } else {
                // Too far for a glide, such as after a jump in the song.
                list.animateScrollToItem(line.coerceAtLeast(0), if (line > 0) -restingPx else 0)
            }
        }

        val colours = MaterialTheme.colorScheme
        LazyColumn(
            Modifier
                .fillMaxSize()
                // A tap that stops a scroll made by hand is only meant for that.
                .tapWhileScrolling(enabled = { list.isScrollInProgress && !reading }, onTap)
                .fadedEdges(),
            list,
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 24.dp,
                // Lets even the last line reach the resting place.
                bottom = if (lyrics.synced) maxHeight * 0.6f else 32.dp,
            ),
        ) {
            itemsIndexed(lyrics.lines) { index, item ->
                val current = index == line
                val colour by animateColorAsState(
                    when {
                        current -> colours.primary
                        lyrics.synced -> colours.onSurface.copy(alpha = 0.5f)
                        else -> colours.onSurface
                    },
                    animationSpec = glide(details.glide, lyrics, line),
                    label = "line",
                )
                val size by animateFloatAsState(if (current || !lyrics.synced) 1f else 0.95f, glide, label = "size")
                Text(
                    item.text,
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (lyrics.synced) 9.dp else 3.dp)
                        .graphicsLayer {
                            scaleX = size
                            scaleY = size
                            transformOrigin = TransformOrigin(if (centred) 0.5f else 0f, 0.5f)
                        }
                        .semantics { selected = current },
                    color = colour,
                    style = textStyle,
                    // The same weight for every line, or lines would wrap differently once they are sung.
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** For as long as this is on screen. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * A list that is scrolling takes every touch as a wish to stop it. These lyrics scroll by themselves,
 * so a tap has to be noticed before the list gets it. At other times the usual click does the work.
 */
@Composable
private fun Modifier.tapWhileScrolling(enabled: () -> Boolean, onTap: () -> Unit): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnTap by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!currentEnabled()) return@awaitEachGesture
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.singleOrNull() ?: break
                if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                if (finger.changedToUp()) {
                    currentOnTap()
                    break
                }
            }
        }
    }
}

private val LyricsSize.sp
    get() = when (this) {
        LyricsSize.Small -> 18f
        LyricsSize.Medium -> 21f
        LyricsSize.Large -> 24f
        LyricsSize.VeryLarge -> 29f
    }

/** How the lyrics move on to [line]: a soft start and a long, gentle stop. */
private fun <T> glide(glide: Glide, lyrics: Lyrics, line: Int): TweenSpec<T> {
    // On a phone set to faster animations, such as David's, these take half as long.
    val ms = when (glide) {
        Glide.Instant -> 0
        Glide.VeryQuick -> 350
        Glide.Quick -> 700
        Glide.Medium -> 1100
        Glide.Gentle -> GENTLE_MS
        Glide.VeryGentle -> atMost(2800, lyrics, line)
        Glide.Slowest -> atMost(4000, lyrics, line)
    }
    return tween(ms, easing = CubicBezierEasing(0.35f, 0f, 0.15f, 1f))
}

/** The slow ones would fall behind when lines follow each other quickly. */
private fun atMost(ms: Long, lyrics: Lyrics, line: Int): Int {
    val untilNext = lyrics.lines.getOrNull(line + 1)?.let { it.startMs - lyrics.lines.getOrElse(line) { _ -> it }.startMs }
    return (untilNext ?: ms).coerceIn(GENTLE_MS.toLong(), ms).toInt()
}

private const val GENTLE_MS = 1500
private const val LOOK_MS = 250L
private const val READING_MS = 4000L
