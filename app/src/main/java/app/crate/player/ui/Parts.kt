package app.crate.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Artist
import app.crate.player.library.Covers
import app.crate.player.playback.Undo
import app.crate.player.settings.Blur
import app.crate.player.settings.Details
import app.crate.player.settings.RowSize
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.withSign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.DragGestureDetector

/** Shows a short message at the bottom, with an Undo button when there is something to undo. */
typealias Announce = (message: String, undo: Undo?) -> Unit

@Composable
fun Symbol(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), contentDescription = null, modifier, tint)

@Composable
fun SymbolButton(@DrawableRes icon: Int, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier) { Icon(painterResource(icon), description) }

/** Shrinks a little under the finger, then springs back past its size and settles. When [calm], it only gives way a bit. */
@Composable
fun Modifier.bouncy(touches: InteractionSource, calm: Boolean = false): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(touches, calm) {
        var moving: Job? = null
        touches.interactions.collect { touch ->
            when (touch) {
                is PressInteraction.Press -> {
                    moving?.cancel()
                    moving = launch { scale.animateTo(if (calm) 0.95f else 0.82f, tween(if (calm) 100 else 140)) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    val shrinking = moving
                    moving = launch {
                        // Even the shortest tap gets the whole movement.
                        shrinking?.join()
                        scale.animateTo(1f, if (calm) tween(180) else springy)
                    }
                }
            }
        }
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

private val springy = spring<Float>(dampingRatio = 0.4f, stiffness = 300f)

/** An icon button that bounces, for the things that control the music. */
@Composable
fun BouncyButton(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    calm: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    IconButton(onClick, modifier.bouncy(touches, calm), enabled, interactionSource = touches, content = icon)
}

/** The new icon fades in over the old one. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    AnimatedContent(
        playing,
        transitionSpec = { (scaleIn(tween(180), 0.85f) + fadeIn(tween(180))) togetherWith fadeOut(tween(120)) },
        label = "play or pause",
    ) {
        Icon(painterResource(if (it) R.drawable.ic_pause else R.drawable.ic_play), if (it) "Pause" else "Play", modifier, tint)
    }

val LocalDetails = compositionLocalOf { Details() }

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.labelLarge,
)

/** Lets a single line of text move along when it is too long, unless that is switched off. Needs [scrollingOverflow]. */
@Composable
fun Modifier.scrollsWhenLong(enabled: Boolean = true): Modifier =
    if (enabled && LocalDetails.current.scrollTitles) {
        basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 3000, initialDelayMillis = 2000)
    } else {
        this
    }

/** The dots at the end of a long line are only for one that doesn't scroll. */
val scrollingOverflow
    @Composable get() = if (LocalDetails.current.scrollTitles) TextOverflow.Clip else TextOverflow.Ellipsis

/** One step of the way back up, at the top of a screen. */
@Composable
fun TrailButton(name: String, onClickLabel: String, onClick: () -> Unit) = Text(
    name,
    Modifier
        .clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.soft)
        .clickable(onClickLabel = onClickLabel, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 10.dp),
    style = MaterialTheme.typography.labelLarge,
    maxLines = 1,
)

/** Corners for a button in a joined row: round at the outside, nearly square in between. */
fun joined(start: Boolean = false, end: Boolean = false): Shape {
    val left = if (start) 26.dp else 8.dp
    val right = if (end) 26.dp else 8.dp
    return RoundedCornerShape(topStart = left, bottomStart = left, topEnd = right, bottomEnd = right)
}

@Composable
fun RowScope.BigButton(
    label: String,
    @DrawableRes icon: Int?,
    shape: Shape,
    main: Boolean = false,
    /** One that has nothing to do now is faint, but keeps its place. */
    enabled: Boolean = true,
    /** Null for a button that only shows what one looks like. */
    onClick: (() -> Unit)?,
) {
    val colours = MaterialTheme.colorScheme
    val content: Color = if (main) colours.onPrimary else colours.onSurface
    Row(
        Modifier
            .weight(1f)
            .height(52.dp)
            .clip(shape)
            .background(if (main) colours.primary else colours.soft)
            .then(if (onClick != null) Modifier.clickable(enabled, onClick = onClick) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Symbol(icon, Modifier.size(22.dp), content)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = content, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** A wide button that leads to a page of its own, with how much is there unless that says little. */
@Composable
fun LinkButton(label: String, @DrawableRes icon: Int, count: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(colours.soft)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text("$count", color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Symbol(R.drawable.ic_chevron, Modifier.padding(start = 4.dp).size(22.dp))
    }
}

/** The square with an icon in front of a row. */
@Composable
fun IconTile(@DrawableRes icon: Int, size: Dp = 48.dp, main: Boolean = false) {
    val colours = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).background(if (main) colours.primary else colours.primaryContainer, RoundedCornerShape(size * 0.29f)),
        contentAlignment = Alignment.Center,
    ) { Symbol(icon, Modifier.size(size / 2), if (main) colours.onPrimary else colours.onPrimaryContainer) }
}

private val RowSize.scale
    get() = when (this) {
        RowSize.Compact -> 0.8f
        RowSize.Normal -> 1f
        RowSize.Large -> 1.25f
    }

private val RowSize.margin
    get() = when (this) {
        RowSize.Compact -> 0.dp
        RowSize.Normal -> 6.dp
        RowSize.Large -> 8.dp
    }

/** At the end of a row that leads somewhere. */
@Composable
fun Leads() = Symbol(R.drawable.ic_chevron, Modifier.padding(end = 12.dp), MaterialTheme.colorScheme.onSurfaceVariant)

/** A row with something in front, a title, a line below it and buttons at the end. */
@Composable
fun ItemRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)?,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colours = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val size = LocalDetails.current.rows
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(shape)
            .then(if (highlighted) Modifier.background(colours.soft) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 60.dp * size.scale)
            .padding(start = 12.dp, top = size.margin, bottom = size.margin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            // Makes covers and icons as big as the rows, whatever they are. Text keeps its size.
            val density = LocalDensity.current
            val scaled = remember(density, size) { Density(density.density * size.scale, density.fontScale / size.scale) }
            CompositionLocalProvider(LocalDensity provides scaled, content = leading)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlighted) colours.accentOnSoft else colours.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = colours.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/**
 * [value], but while it is [unseen] only once it has stopped changing. That keeps what is out of sight
 * from taking time away from what moves on screen.
 */
@Composable
fun <T> whenQuiet(value: T, unseen: Boolean): T {
    var shown by remember { mutableStateOf(value) }
    LaunchedEffect(value, unseen) {
        if (unseen) delay(700)
        shown = value
    }
    return if (unseen) shown else value
}

/**
 * For a list straight on a picture, where a hard edge would show. [scrolled] is how far the list is
 * from its start, so that its first line isn't faded while it is at rest.
 */
fun Modifier.fadedEdges(atEnd: Boolean = true, scrolled: () -> Float = { Float.MAX_VALUE }) = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = (28.dp.toPx() / size.height).coerceAtMost(0.5f)
        val top = (scrolled() / size.height).coerceIn(0f, edge)
        drawRect(
            Brush.verticalGradient(
                0f to if (top > 0f) Color.Transparent else Color.Black,
                top to Color.Black,
                1 - edge to Color.Black,
                1f to if (atEnd) Color.Transparent else Color.Black,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

class SwipeAction(
    val label: String,
    @DrawableRes val icon: Int,
    /** The row leaves the list, so it slides on instead of back. */
    val takesRowAway: Boolean = false,
    val action: () -> Unit,
)

/**
 * Runs an action when the row is dragged far enough and let go, then slides back. Android keeps
 * swipes that start at the very edge of the screen for its own back gesture, and cancels ours.
 */
@Composable
fun SwipeRow(
    modifier: Modifier = Modifier,
    right: SwipeAction? = null,
    left: SwipeAction? = null,
    content: @Composable () -> Unit,
) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentRight by rememberUpdatedState(right)
    val currentLeft by rememberUpdatedState(left)
    val colours = MaterialTheme.colorScheme

    Box(modifier.fillMaxWidth().clipToBounds()) {
        val shown = if (offset.value > 0) right else if (offset.value < 0) left else null
        if (shown != null) {
            Row(
                Modifier.matchParentSize().background(colours.primary).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(
                    10.dp,
                    if (offset.value > 0) Alignment.Start else Alignment.End,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = @Composable {
                    Text(shown.label, color = colours.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
                if (offset.value < 0) label()
                Symbol(shown.icon, tint = colours.onPrimary)
                if (offset.value > 0) label()
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                // Only while it moves. At rest, what is behind the list shows through.
                .drawBehind { if (offset.value != 0f) drawRect(colours.surface) }
                .pointerInput(Unit) {
                    val threshold = 96.dp.toPx()
                    var dragged = 0f
                    fun action() = if (dragged > 0) currentRight else currentLeft
                    fun slideBack() = scope.launch { offset.animateTo(0f) }
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragCancel = { slideBack() },
                        onDragEnd = {
                            val chosen = action().takeIf { abs(dragged) >= threshold }
                            if (chosen?.takesRowAway == true) {
                                scope.launch {
                                    offset.animateTo(size.width.toFloat().withSign(dragged), tween(200))
                                    chosen.action()
                                }
                            } else {
                                chosen?.action?.invoke()
                                slideBack()
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        val before = abs(dragged) >= threshold
                        dragged += amount
                        val target = if (action() == null) 0f else dragged
                        if (!before && abs(target) >= threshold) {
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        }
                        scope.launch { offset.snapTo(target) }
                    }
                },
        ) { content() }
    }
}

/** Changes how long something in [content] has to be held. */
@Composable
fun WithHold(ms: Long, content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val changed = remember(usual, ms) {
        object : ViewConfiguration by usual {
            override val longPressTimeoutMillis get() = ms
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides changed, content)
}

/** Long enough for a thumb that lands here to scroll, and shorter than Android's own. */
private const val PICK_UP_MS = 300L

/**
 * What a row is moved by, once it has been held for a moment. It sits where a thumb scrolls, so just
 * touching it does nothing. [draggable] makes the modifier that moves the row.
 */
@Composable
fun DragHandle(name: String, draggable: (DragGestureDetector) -> Modifier) {
    val haptics = LocalHapticFeedback.current
    val afterHold = remember(haptics) {
        DragGestureDetector { onStart, onEnd, onCancel, onDrag ->
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onStart(it)
                },
                onEnd, onCancel, onDrag,
            )
        }
    }
    WithHold(PICK_UP_MS) {
        IconButton(onClick = {}, draggable(afterHold)) { Icon(painterResource(R.drawable.ic_drag), "Drag $name") }
    }
}

/** Covers that were shown lately, so showing them again doesn't load them again. */
class CoverLoader(private val covers: Covers) {
    private class Recent(bytes: Int) : LruCache<String, Bitmap>(bytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val small = Recent(8 * 1024 * 1024)
    // Room for the song that is playing and the ones on either side.
    private val large = Recent(covers.largeSize * covers.largeSize * 4 * 5)
    private val medium = Recent(covers.largeSize * covers.largeSize * 4 * 3)
    private val blurred = Recent(256 * 1024) // By cover and how blurred it is.

    fun ready(key: String): Bitmap? = small[key]

    /** Half as wide as the large cover. Until it is there, the small one. */
    fun readyMedium(key: String): Bitmap? = medium[key] ?: small[key]

    /** The large cover, or the small one until that is there. */
    fun readyLarge(key: String): Bitmap? = large[key] ?: small[key]

    fun readyBlurred(key: String, blur: Blur): Bitmap? = blurred["$key $blur"]

    suspend fun load(key: String): Bitmap? = load(small, key) { BitmapFactory.decodeFile(covers.small(key).path) }

    suspend fun loadLarge(key: String): Bitmap? = load(large, key) { BitmapFactory.decodeFile(covers.large(key).path) }

    suspend fun loadMedium(key: String): Bitmap? = load(medium, key) {
        BitmapFactory.decodeFile(covers.large(key).path, BitmapFactory.Options().apply { inSampleSize = 2 })
    }

    /** A tiny soft version, made to be stretched over the whole screen. */
    suspend fun loadBlurred(key: String, blur: Blur): Bitmap? = load(blurred, "$key $blur") {
        BitmapFactory.decodeFile(covers.small(key).path)?.let { blurred(it, blur.reach) }
    }

    /** The hue and saturation of the cover as a whole. */
    suspend fun loadColour(key: String, blur: Blur): Pair<Float, Float>? {
        val picture = loadBlurred(key, blur) ?: return null
        return withContext(Dispatchers.Default) {
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            fun average(shift: Int) = pixels.sumOf { it shr shift and 0xFF } / pixels.size
            val hsv = FloatArray(3).also { android.graphics.Color.RGBToHSV(average(16), average(8), average(0), it) }
            hsv[0] to hsv[1].coerceAtMost(0.6f)
        }
    }

    private suspend fun load(recent: Recent, key: String, make: () -> Bitmap?): Bitmap? =
        recent[key] ?: withContext(Dispatchers.IO) {
            make()?.also {
                // Hands it to the graphics chip now, instead of during the first frame that shows it.
                it.prepareToDraw()
                recent.put(key, it)
            }
        }
}

/** How far the colours run into each other, in pixels of the tiny picture. */
private val Blur.reach
    get() = when (this) {
        Blur.Off -> 0
        Blur.VerySlight -> 1
        Blur.Slight -> 2
        Blur.Medium -> 4
        Blur.Strong -> 6
        Blur.VeryStrong -> 9
    }

private fun blurred(picture: Bitmap, reach: Int): Bitmap {
    val size = 48
    var from = IntArray(size * size)
    var to = IntArray(size * size)
    Bitmap.createScaledBitmap(picture, size, size, true).getPixels(from, 0, size, 0, 0, size, size)
    // Averaging each pixel with its neighbours three times over looks like a real blur. Each round
    // goes along the rows and turns the picture, so two rounds cover both directions.
    repeat(6) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                var red = 0
                var green = 0
                var blue = 0
                for (step in -reach..reach) {
                    val pixel = from[y * size + (x + step).coerceIn(0, size - 1)]
                    red += pixel shr 16 and 0xFF
                    green += pixel shr 8 and 0xFF
                    blue += pixel and 0xFF
                }
                val count = 2 * reach + 1
                to[x * size + y] = 0xFF shl 24 or (red / count shl 16) or (green / count shl 8) or blue / count
            }
        }
        from = to.also { to = from }
    }
    return Bitmap.createBitmap(from, size, size, Bitmap.Config.ARGB_8888)
}

/** The pictures of artists that have one, by the key of the artist. */
val LocalArtistPictures = compositionLocalOf<Map<String, String>> { emptyMap() }

/** Without a picture of their own, it is the cover of their newest album. */
@Composable
fun pictureOf(artist: Artist): String? = LocalArtistPictures.current[artist.key] ?: artist.cover

val LocalCovers = compositionLocalOf<CoverLoader?> { null }

@Composable
fun Cover(key: String?, size: Dp, shape: Shape = RoundedCornerShape(size / 5)) {
    val loader = LocalCovers.current
    val picture by produceState(key?.let { loader?.ready(it) }, key) {
        value = key?.let { loader?.load(it) }
    }
    CoverPicture(picture, shape, Modifier.size(size))
}

/** For covers that are bigger than in a list, but don't fill the screen. */
@Composable
fun MediumCover(key: String?, size: Dp, shape: Shape = RoundedCornerShape(18.dp)) {
    val loader = LocalCovers.current
    val picture by produceState(key?.let { loader?.readyMedium(it) }, key) {
        value = key?.let { loader?.loadMedium(it) }
    }
    CoverPicture(picture, shape, Modifier.size(size))
}

/** One in a grid. Fills the square it is given. */
@Composable
fun TileCover(key: String?, shape: Shape, modifier: Modifier = Modifier) {
    val loader = LocalCovers.current
    val picture by produceState(key?.let { loader?.readyMedium(it) }, key) {
        value = key?.let { loader?.loadMedium(it) }
    }
    CoverPicture(picture, shape, modifier.aspectRatio(1f))
}

/** The cover on now playing. Fills the square it is given. */
@Composable
fun LargeCover(key: String?, shape: Shape, modifier: Modifier = Modifier) {
    val loader = LocalCovers.current
    val picture by produceState(key?.let { loader?.readyLarge(it) }, key) {
        value = key?.let { loader?.loadLarge(it) }
    }
    CoverPicture(picture, shape, modifier.aspectRatio(1f))
}

@Composable
private fun CoverPicture(picture: Bitmap?, shape: Shape, modifier: Modifier) = Box(
    modifier.clip(shape).background(MaterialTheme.colorScheme.soft),
    contentAlignment = Alignment.Center,
) {
    if (picture != null) {
        Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    } else {
        Symbol(R.drawable.ic_note, Modifier.fillMaxSize(0.5f), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
