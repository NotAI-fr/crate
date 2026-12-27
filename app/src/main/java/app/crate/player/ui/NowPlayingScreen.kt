package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Equaliser
import app.crate.player.library.Lyrics
import app.crate.player.library.Song
import app.crate.player.library.findLyrics
import app.crate.player.library.flacBits
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.playback.Repeat
import app.crate.player.playback.ShuffleKind
import app.crate.player.settings.Blur
import app.crate.player.settings.Corners
import app.crate.player.settings.InfoLines
import app.crate.player.settings.PlayerButton
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is only read from the file while its song is on now playing. */
class SongExtras(val lyrics: Lyrics?, val bits: Int?, /** See [NowPlayingScreen]. */ val edits: Int)

@Composable
fun NowPlayingScreen(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    queueSheet: Sheet,
    /** Nothing is moving, so there is time to prepare things. */
    settled: Boolean,
    showLyrics: Boolean,
    onShowLyrics: (Boolean) -> Unit,
    liked: Boolean,
    onLike: () -> Unit,
    onRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    links: SongLinks,
    /** Another number when files may have changed, so that lyrics are read again. */
    edits: Int,
    /** Null when it already fills the screen. */
    onFullScreen: (() -> Unit)?,
    onStop: () -> Unit,
    equaliser: Equaliser,
    /** Leads to the equaliser in the settings. */
    onEqualiser: () -> Unit,
    announce: Announce,
    modifier: Modifier = Modifier,
) {
    val song = current.song
    // The song itself only changes once its cover has slid in. What is written about it doesn't wait for that.
    var swipedTo by remember { mutableStateOf<QueueEntry?>(null) }
    val coming = swipedTo?.takeIf { it.id != current.id }
    LaunchedEffect(current.id) { if (swipedTo?.id == current.id) swipedTo = null }
    val written = (coming ?: current).song

    // Read for the neighbours as well, so that it is there when they are swiped to.
    val extras = remember { HashMap<String, SongExtras>() }
    var readings by remember { mutableIntStateOf(0) }
    LaunchedEffect(song.path, state.following?.song?.path, state.preceding?.song?.path, edits) {
        suspend fun read(path: String) {
            if (extras[path]?.edits != edits) extras[path] = withContext(Dispatchers.IO) { File(path).let { SongExtras(findLyrics(it), flacBits(it), edits) } }
        }
        if (extras[song.path]?.edits != edits) {
            read(song.path)
            readings++
        }
        val neighbours = listOfNotNull(state.following, state.preceding).map { it.song.path }
        // Not while a cover may still be sliding.
        delay(500)
        neighbours.forEach { read(it) }
        extras.keys.retainAll(neighbours.toSet() + song.path)
    }
    // Null while it is being read.
    fun extrasOf(song: Song) = readings.let { extras[song.path] }
    val known = extrasOf(song)

    val beat = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    val covers = LocalCovers.current
    val details = LocalDetails.current
    val blur = details.blur
    val coverShape = RoundedCornerShape(details.corners.radius)
    LaunchedEffect(state.following, state.preceding, blur) {
        // Ready before a swipe or the end of the song brings them on screen.
        listOfNotNull(state.following, state.preceding).forEach { entry ->
            entry.song.cover?.let {
                covers?.loadLarge(it)
                if (blur != Blur.Off) covers?.loadBlurred(it, blur)
            }
        }
    }

    var showSound by rememberSaveable { mutableStateOf(false) }
    if (showSound) SoundPanel(equaliser, onEqualiser) { showSound = false }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Backdrop(song.cover.takeIf { blur != Blur.Off }, blur)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sideBySide = if (maxWidth > maxHeight) sideBySide(maxWidth, maxHeight) else null
            // Only this part changes for lyrics and the queue. Everything below it stays put.
            val upper = @Composable { space: Modifier ->
                Box(space.fillMaxSize().clipToBounds().onSizeChanged { queueSheet.height = it.height.toFloat() }) {
                    AnimatedContent(
                        showLyrics,
                        // Makes way for the queue as that comes up.
                        Modifier
                            .graphicsLayer {
                                alpha = (1 - queueSheet.shown * 1.4f).coerceIn(0f, 1f)
                                scaleX = 1 - queueSheet.shown * 0.1f
                                scaleY = scaleX
                            }
                            .then(if (queueSheet.covers) Modifier.clearAndSetSemantics {} else Modifier),
                        transitionSpec = { switching },
                        label = "cover or lyrics",
                    ) { lyrics ->
                        if (lyrics) {
                            LyricsView(current.id, known != null, known?.lyrics, queue, Modifier.centred()) { onShowLyrics(false) }
                        } else {
                            SwipeThrough(state, current, queue, Modifier.fillMaxSize(), { swipedTo = it }) { entry ->
                                Box(Modifier.fillMaxSize().centred().padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center) {
                                    LargeCover(
                                        entry.song.cover,
                                        coverShape,
                                        Modifier
                                            .clip(coverShape)
                                            .combinedClickable(
                                                onClickLabel = "Show the lyrics",
                                                onLongClickLabel = if (liked) "Unlike" else "Like",
                                                onLongClick = {
                                                    onLike()
                                                    scope.launch {
                                                        beat.snapTo(0f)
                                                        beat.animateTo(1f, tween(1400))
                                                    }
                                                },
                                            ) { onShowLyrics(true) }
                                            .semantics { contentDescription = "Cover" },
                                    )
                                }
                            }
                        }
                    }
                    HeldHeart(liked, { beat.value }, Modifier.align(Alignment.Center))
                    // Made as soon as now playing has settled, so it only has to move when it is wanted.
                    if (settled || queueSheet.visible) {
                        QueuePanel(
                            whenQuiet(state, unseen = !queueSheet.visible),
                            queue,
                            queueSheet,
                            announce,
                            Modifier
                                .centred()
                                .follows(queueSheet)
                                .graphicsLayer { alpha = queueSheet.shown }
                                .then(if (queueSheet.visible) Modifier else Modifier.clearAndSetSemantics {})
                                .nestedScroll(rememberPullToClose(queueSheet)),
                        )
                    }
                }
            }
            // The buttons matter more than these lines, when the screen is too low for both.
            val scale = LocalDensity.current.fontScale
            val info = when {
                sideBySide == null || sideBySide.height >= 306.dp * scale -> details.info
                sideBySide.height >= 284.dp * scale && details.info != InfoLines.Off -> InfoLines.One
                else -> InfoLines.Off
            }
            val toggleLyrics = {
                // From the queue, this always leads to the lyrics.
                onShowLyrics(queueSheet.isOpen || !showLyrics)
                queueSheet.close()
            }
            val toggleQueue = { if (queueSheet.isOpen) queueSheet.close() else queueSheet.open() }
            val controls = @Composable { space: Modifier ->
                Column(space.centred().padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Titles(written, links.artist, Modifier.weight(1f))
                        if (PlayerButton.Speaker !in details.hiddenButtons) SymbolButton(R.drawable.ic_volume, "Speaker and sound") { showSound = true }
                        SongMenu(state, song, known?.bits, queue, links, onRadio, onAddToPlaylist, onFullScreen, onStop, Modifier.dotsAtTheEdge()) { button ->
                            when (button) {
                                PlayerButton.Shuffle -> MenuEntry(state.shuffleKind.title, state.shuffleKind.icon, state.shuffled, queue::toggleShuffle)
                                PlayerButton.Repeat -> MenuEntry(
                                    when (state.repeat) {
                                        Repeat.Off -> "Repeat"
                                        Repeat.All -> "Repeat, all songs"
                                        Repeat.One -> "Repeat, this song"
                                    },
                                    if (state.repeat == Repeat.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                                    state.repeat != Repeat.Off,
                                    queue::cycleRepeat,
                                )
                                PlayerButton.Consume -> MenuEntry("Consume", R.drawable.ic_consume, state.consume, queue::toggleConsume)
                                PlayerButton.Like -> MenuEntry(
                                    if (liked) "Unlike" else "Like",
                                    if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                                    action = onLike,
                                )
                                PlayerButton.Lyrics -> MenuEntry("Lyrics", R.drawable.ic_lyrics, showLyrics, toggleLyrics)
                                PlayerButton.Queue -> MenuEntry("Queue", R.drawable.ic_queue, action = toggleQueue)
                                PlayerButton.Speaker -> MenuEntry("Speaker and sound", R.drawable.ic_volume) { showSound = true }
                            }
                        }
                    }
                    ProgressBar(current, state.playing, queue, coming)
                    PlayButtons(state, queue)
                    Modes(
                        state,
                        queue,
                        announce,
                        liked = liked,
                        onLike = onLike,
                        showLyrics = showLyrics && !queueSheet.isOpen,
                        onLyrics = toggleLyrics,
                        queueOpen = queueSheet.isOpen,
                        onQueue = toggleQueue,
                    )
                    Info(info, written, extrasOf(written)?.bits, links)
                }
            }
            CompositionLocalProvider(LocalGlass provides if (blur == Blur.Off) null else glassFrom(song.cover, blur)) {
                if (sideBySide != null) {
                    // Both parts keep their contents 20 dp away from their own sides.
                    Row(
                        Modifier.height(sideBySide.height).align(Alignment.CenterStart),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.width(sideBySide.margin - 20.dp))
                        upper(Modifier.width(sideBySide.cover + 40.dp))
                        Spacer(Modifier.width(sideBySide.gap - 40.dp))
                        controls(Modifier.width(sideBySide.controls + 40.dp))
                    }
                } else {
                    Column(Modifier.safeDrawingPadding()) {
                        upper(Modifier.weight(1f))
                        controls(Modifier)
                    }
                }
            }
        }
    }
}

/** Lines the dots themselves up with the end of the progress bar, instead of the wide button around them. */
private fun Modifier.dotsAtTheEdge() = layout { measurable, constraints ->
    val button = measurable.measure(constraints)
    // The dots are 4 dp wide, in the middle of the button.
    val beside = button.width / 2 - 2.dp.roundToPx()
    layout(button.width - beside, button.height) { button.placeRelative(0, 0) }
}

/** Where the cover and the buttons go when they are next to each other. */
private class SideBySide(val margin: Dp, val cover: Dp, val gap: Dp, val controls: Dp, val height: Dp)

/**
 * Keeps the two in the middle of the whole screen, with as much room before, between and after them. What
 * the camera and Android's bars take on one side is left free on the other side as well.
 */
@Composable
private fun sideBySide(width: Dp, height: Dp): SideBySide {
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val sides = maxOf(bars.calculateLeftPadding(direction), bars.calculateRightPadding(direction))
    val free = height - maxOf(bars.calculateTopPadding(), bars.calculateBottomPadding()) * 2
    val small = width < 600.dp
    val margin = maxOf(sides, if (small) 24.dp else 48.dp)
    val gap = if (small) 40.dp else margin
    val room = width - margin * 2 - gap
    val cover = minOf(free - 24.dp, room / 2, 600.dp)
    val controls = minOf(room - cover, 480.dp)
    val spare = (room - cover - controls) / 3
    return SideBySide(margin + spare, cover, gap + spare, controls, free)
}

private val Corners.radius
    get() = when (this) {
        Corners.Square -> 0.dp
        Corners.Slight -> 10.dp
        Corners.Rounded -> 24.dp
        Corners.Round -> 48.dp
    }

/** Shows for a moment what holding the cover did. [beat] runs from 0 to 1. */
@Composable
private fun HeldHeart(liked: Boolean, beat: () -> Float, modifier: Modifier) {
    val showing by remember { derivedStateOf { beat() < 1f } }
    if (!showing) return
    val colours = MaterialTheme.colorScheme
    Box(
        modifier
            .graphicsLayer {
                val grown = (beat() * 5).coerceAtMost(1f)
                alpha = grown.coerceAtMost((1 - beat()) * 4)
                scaleX = 0.6f + 0.4f * grown
                scaleY = scaleX
            }
            .size(112.dp)
            .background(colours.primary, CircleShape),
        Alignment.Center,
    ) { Symbol(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, Modifier.size(56.dp), colours.onPrimary) }
}

private val switching = (fadeIn(tween(300)) + scaleIn(tween(300), 0.94f)) togetherWith fadeOut(tween(150))

/**
 * The cover, blurred and faded far enough that text on top stays readable. A new one is drawn over the
 * one before in a single go, because layers of this size are a lot of work for a simple phone.
 */
@Composable
private fun Backdrop(cover: String?, blur: Blur) {
    val loader = LocalCovers.current
    val colours = MaterialTheme.colorScheme
    val surface = colours.surface
    val strength = remember(colours) { colours.fadeOverCover() }
    val fade = remember { Animatable(1f) }
    var below by remember { mutableStateOf<ImageBitmap?>(null) }
    var above by remember { mutableStateOf(cover?.let { loader?.readyBlurred(it, blur) }?.asImageBitmap()) }
    LaunchedEffect(cover, blur) {
        val picture = cover?.let { loader?.loadBlurred(it, blur) }?.asImageBitmap()
        if (picture?.asAndroidBitmap() === above?.asAndroidBitmap()) return@LaunchedEffect
        fade.snapTo(0f)
        below = above
        above = picture
        fade.animateTo(1f, tween(400))
        below = null
    }
    Canvas(Modifier.fillMaxSize()) {
        val tint = ColorFilter.tint(surface.copy(alpha = strength), BlendMode.SrcAtop)
        below?.let { drawFilling(it, 1f, tint) }
        above.let { if (it != null) drawFilling(it, fade.value, tint) else drawRect(surface, alpha = fade.value) }
    }
}

private fun DrawScope.drawFilling(picture: ImageBitmap, alpha: Float, tint: ColorFilter) {
    val scale = maxOf(size.width / picture.width, size.height / picture.height)
    val shown = IntSize(ceil(picture.width * scale).toInt(), ceil(picture.height * scale).toInt())
    val corner = IntOffset(((size.width - shown.width) / 2).toInt(), ((size.height - shown.height) / 2).toInt())
    drawImage(picture, dstOffset = corner, dstSize = shown, alpha = alpha, colorFilter = tint)
}

@Composable
private fun Titles(song: Song, onOpenArtist: (() -> Unit)?, modifier: Modifier) = Crossfade(song, modifier, tween(200), "titles") {
    Column {
        Text(
            it.title,
            Modifier.scrollsWhenLong(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = scrollingOverflow,
        )
        // Keeps its line without an artist, so the buttons are in the same place for every song.
        Text(
            it.artist.orEmpty(),
            if (onOpenArtist != null && it.artist != null) {
                Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Show this artist", onClick = onOpenArtist)
            } else {
                Modifier
            }.scrollsWhenLong(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = scrollingOverflow,
        )
    }
}

@Composable
private fun PlayButtons(state: QueueState, queue: PlayQueue) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(R.drawable.ic_skip_previous, "Previous song", enabled = true, queue::previous)
        val touches = remember { MutableInteractionSource() }
        Box(
            Modifier
                .weight(1f, fill = false)
                .widthIn(max = 116.dp)
                .fillMaxWidth()
                .height(68.dp)
                .bouncy(touches, calm = true)
                .clip(CircleShape)
                .background(colours.primary)
                .clickable(touches, LocalIndication.current, role = Role.Button, onClick = queue::togglePlaying),
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseIcon(state.playing, Modifier.size(36.dp), colours.onPrimary)
        }
        SkipButton(R.drawable.ic_skip_next, "Next song", state.following != null, queue::next)
    }
}

/** The three buttons get narrower together where there is little room. */
@Composable
private fun RowScope.SkipButton(@DrawableRes icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) =
    BouncyButton(Modifier.weight(0.55f, fill = false).size(64.dp), enabled, onClick = onClick) { Icon(painterResource(icon), description, Modifier.size(38.dp)) }

@Composable
private fun Modes(
    state: QueueState,
    queue: PlayQueue,
    announce: Announce,
    liked: Boolean,
    onLike: () -> Unit,
    showLyrics: Boolean,
    onLyrics: () -> Unit,
    queueOpen: Boolean,
    onQueue: () -> Unit,
) {
    val shown = PlayerButton.entries - LocalDetails.current.hiddenButtons - PlayerButton.Speaker
    if (shown.isEmpty()) return
    // With only a few, they stay near each other.
    val spread = if (shown.size > 3) Arrangement.SpaceBetween else Arrangement.SpaceEvenly
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), spread) {
        for (button in shown) key(button) {
            when (button) {
                PlayerButton.Shuffle -> ShuffleButton(state, queue, announce)
                PlayerButton.Repeat -> RepeatButton(state, queue)
                PlayerButton.Consume -> ConsumeButton(state, queue)
                PlayerButton.Like -> ModeButton(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, "Like", liked, onClick = onLike)
                PlayerButton.Lyrics -> ModeButton(R.drawable.ic_lyrics, "Lyrics", showLyrics, onClick = onLyrics)
                PlayerButton.Queue -> ModeButton(R.drawable.ic_queue, "Queue", queueOpen, onClick = onQueue)
                PlayerButton.Speaker -> Unit
            }
        }
    }
}

/** The see-through colour of buttons that are on, on top of a blurred cover. Null anywhere else. */
private val LocalGlass = compositionLocalOf<State<Color>?> { null }

/** The cover's own colour, light enough to stand out. The blurred cover shines through, like frosted glass. */
@Composable
private fun glassFrom(cover: String?, blur: Blur): State<Color> {
    val loader = LocalCovers.current
    val colours = MaterialTheme.colorScheme
    val dark = colours.surface.luminance() < 0.5f
    val plain = colours.onSurface.copy(alpha = 0.16f)
    val glass by produceState(plain, cover, plain, blur) {
        val hue = cover?.let { loader?.loadColour(it, blur) }
        value = hue?.let { (h, s) -> Color.hsl(h, s, if (dark) 0.72f else 0.45f, 0.34f) } ?: plain
    }
    return animateColorAsState(glass, tween(400), label = "glass")
}

/** Holding it opens the kinds of shuffle. Swiping it sideways goes straight to the next or previous one. */
@Composable
fun RowScope.ShuffleButton(state: QueueState, queue: PlayQueue, announce: Announce) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val say by rememberUpdatedState(announce)
    val goOn = remember(queue) {
        { steps: Int ->
            val kinds = ShuffleKind.entries
            val kind = kinds[(queue.state.value!!.shuffleKind.ordinal + steps).mod(kinds.size)]
            queue.shuffleAs(kind)
            say(if (kind == ShuffleKind.Normal) "Normal shuffle" else kind.title, null)
        }
    }
    ModeButton(
        state.shuffleKind.icon,
        "Shuffle",
        state.shuffled,
        if (state.shuffled) "On, ${state.shuffleKind.name}" else "Off",
        Hold("Choose how to shuffle", goOn) { choosing = true },
        queue::toggleShuffle,
    )
    if (choosing) ShuffleSheet(state, queue) { choosing = false }
}

@Composable
private fun ShuffleSheet(state: QueueState, queue: PlayQueue, onClosed: () -> Unit) = BottomSheet(
    onClosed,
    header = { SheetHeader("Shuffle", "How to mix the songs") { IconTile(R.drawable.ic_shuffle) } },
) { close ->
    for (kind in ShuffleKind.entries) {
        val about = when (kind) {
            ShuffleKind.Normal -> "Fully random"
            ShuffleKind.Smart -> "More of what you enjoy, with some rarely played songs in between"
            ShuffleKind.Fresh -> "Songs you haven't heard in a while"
        }
        SheetRow(kind.name, kind.icon, chosen = kind == state.shuffleKind, about) { close { queue.shuffleAs(kind) } }
    }
}

@get:DrawableRes
private val ShuffleKind.icon: Int
    get() = when (this) {
        ShuffleKind.Normal -> R.drawable.ic_shuffle
        ShuffleKind.Smart -> R.drawable.ic_shuffle_smart
        ShuffleKind.Fresh -> R.drawable.ic_shuffle_fresh
    }

/** What holding a button does, and swiping it sideways: 1 to go on like with a cover, -1 to go back. */
class Hold(val label: String, val onSwipe: (steps: Int) -> Unit, val action: () -> Unit)

/** Much shorter than Android's own, which feels slow for a button. Still longer than a calm tap. */
private const val HOLD_MS = 220L

/** Reacts as soon as the finger has gone far enough, once for each swipe. */
@Composable
private fun Modifier.sideSwipes(onSwipe: (steps: Int) -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(onSwipe) {
        var moved = 0f
        var done = false
        detectHorizontalDragGestures(onDragStart = { moved = 0f; done = false }) { change, amount ->
            change.consume()
            moved += amount
            if (!done && abs(moved) >= 12.dp.toPx()) {
                done = true
                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                onSwipe(if (moved < 0) 1 else -1)
            }
        }
    }
}

@Composable
fun RowScope.ConsumeButton(state: QueueState, queue: PlayQueue) =
    ModeButton(R.drawable.ic_consume, "Consume", state.consume, onClick = queue::toggleConsume)

@Composable
fun RowScope.RepeatButton(state: QueueState, queue: PlayQueue) = ModeButton(
    if (state.repeat == Repeat.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
    "Repeat",
    state.repeat != Repeat.Off,
    when (state.repeat) {
        Repeat.Off -> "Off"
        Repeat.All -> "All songs"
        Repeat.One -> "This song"
    },
    onClick = queue::cycleRepeat,
)

@Composable
fun RowScope.ModeButton(
    @DrawableRes icon: Int,
    description: String,
    on: Boolean,
    /** What is read out about it. Null when it only does something once. */
    spoken: String? = if (on) "On" else "Off",
    hold: Hold? = null,
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val glass = LocalGlass.current
    val solid = colours.primaryContainer
    val filled = animateFloatAsState(if (on) 1f else 0f, label = "background")
    val content by animateColorAsState(if (on && glass == null) colours.onPrimaryContainer else colours.onSurface, label = "icon")
    val touches = remember { MutableInteractionSource() }
    val place = Modifier.weight(1f, fill = false)
    val button = @Composable {
        Box(
            place
                .widthIn(max = 56.dp)
                .fillMaxWidth()
                .height(48.dp)
                // Its place at the edge of the screen would otherwise make a swipe go back.
                .then(if (hold != null) Modifier.systemGestureExclusion().sideSwipes(hold.onSwipe) else Modifier)
                .bouncy(touches)
                .combinedClickable(
                    touches,
                    indication = null,
                    role = Role.Button,
                    onLongClickLabel = hold?.label,
                    onLongClick = hold?.action,
                    onClick = onClick,
                )
                .semantics { if (spoken != null) stateDescription = spoken },
            contentAlignment = Alignment.Center,
        ) {
            // Smaller than what reacts to the finger, so that two next to each other don't touch.
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(15.dp))
                    // The colour is only looked up while drawing, so a new song doesn't rebuild the buttons.
                    .drawBehind { drawRect(glass?.value ?: solid, alpha = filled.value) }
                    .indication(touches, LocalIndication.current),
            )
            Icon(painterResource(icon), description, Modifier.size(24.dp), content)
        }
    }
    if (hold != null) WithHold(HOLD_MS, button) else button()
}

@Composable
private fun Info(lines: InfoLines, song: Song, bits: Int?, links: SongLinks) = Column(
    Modifier.fillMaxWidth().padding(vertical = 4.dp),
) {
    if (lines == InfoLines.Off) return@Column
    val about = albumLine(song)
    // A single line is more use with something in it.
    val first = if (lines == InfoLines.One && about.isEmpty()) fileLine(song, bits) else about
    InfoLine(first, if (links.album != null) "Show this album" else "Open its folder", links.album ?: links.folder)
    if (lines == InfoLines.Two) InfoLine(fileLine(song, bits), "Open its folder", links.folder)
}

@Composable
private fun InfoLine(line: String, leadsTo: String, onOpen: () -> Unit) {
    Text(
        line,
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = leadsTo, onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
