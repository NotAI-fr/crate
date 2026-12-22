package app.crate.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Covers
import app.crate.player.playback.Undo
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows a short message at the bottom, with an Undo button when there is something to undo. */
typealias Announce = (message: String, undo: Undo?) -> Unit

@Composable
fun Symbol(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), contentDescription = null, modifier, tint)

@Composable
fun SymbolButton(@DrawableRes icon: Int, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier) { Icon(painterResource(icon), description) }

@Composable
fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.labelLarge,
)

/** The square with an icon in front of a row. */
@Composable
fun IconTile(@DrawableRes icon: Int, size: Dp = 48.dp) = Box(
    Modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
    contentAlignment = Alignment.Center,
) { Symbol(icon, tint = MaterialTheme.colorScheme.onPrimaryContainer) }

/** A row with something in front, a title, a line below it and buttons at the end. */
@Composable
fun ItemRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colours = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(shape)
            .then(if (highlighted) Modifier.background(colours.soft) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 60.dp)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlighted) colours.primary else colours.onSurface,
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

class MenuEntry(val label: String, @DrawableRes val icon: Int, val action: () -> Unit)

/** The three dots at the end of a row. */
@Composable
fun MoreMenu(description: String, entries: () -> List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        SymbolButton(R.drawable.ic_more, description) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            entries().forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.label) },
                    leadingIcon = { Symbol(entry.icon) },
                    onClick = {
                        open = false
                        entry.action()
                    },
                )
            }
        }
    }
}

class SwipeAction(val label: String, @DrawableRes val icon: Int, val action: () -> Unit)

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
                .background(colours.surface)
                .pointerInput(Unit) {
                    val threshold = 96.dp.toPx()
                    var dragged = 0f
                    fun action() = if (dragged > 0) currentRight else currentLeft
                    fun slideBack() = scope.launch { offset.animateTo(0f) }
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragCancel = { slideBack() },
                        onDragEnd = {
                            if (abs(dragged) >= threshold) action()?.action?.invoke()
                            slideBack()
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

/** Small covers that were shown lately, so scrolling back doesn't load them again. */
class CoverLoader(private val covers: Covers) {
    private val recent = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun ready(key: String): Bitmap? = recent[key]

    suspend fun load(key: String): Bitmap? = ready(key) ?: withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(covers.small(key).path)?.also { recent.put(key, it) }
    }
}

val LocalCovers = compositionLocalOf<CoverLoader?> { null }

@Composable
fun Cover(key: String?, size: Dp) {
    val loader = LocalCovers.current
    val picture by produceState(key?.let { loader?.ready(it) }, key) {
        value = key?.let { loader?.load(it) }
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size / 5))
            .background(MaterialTheme.colorScheme.soft),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = picture
        if (bitmap != null) {
            Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Symbol(R.drawable.ic_note, Modifier.size(size / 2), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
