package app.crate.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Where something is that slides up from the bottom and down again: now playing, or the queue in it. */
class Sheet(open: MutableState<Boolean>, private val scope: CoroutineScope) {
    /** Where it is, or is going. */
    var isOpen by open
        private set

    /** 0 is out of sight below, 1 is all the way up. */
    private val place = Animatable(if (isOpen) OPEN else BELOW)

    var height = 1f

    val visible by derivedStateOf { place.value > BELOW }

    /** Nothing behind it can be seen. */
    val covers by derivedStateOf { place.value == OPEN }

    /** From 0, out of sight, to 1, all the way up. */
    val shown: Float get() = place.value
    val offset: Float get() = (OPEN - place.value) * height

    fun open() = settle(true, OPEN)

    fun close() = settle(false, BELOW)

    /** Without an animation, for when it can't be seen anyway. */
    fun closeAtOnce() {
        isOpen = false
        scope.launch(start = CoroutineStart.UNDISPATCHED) { place.snapTo(BELOW) }
    }

    private fun settle(open: Boolean, target: Float) {
        isOpen = open
        scope.launch { place.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) }
    }

    fun drag(amount: Float) {
        val target = (place.value - amount / height).coerceIn(BELOW, OPEN)
        // At once, because several moves can arrive before the next frame.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { place.snapTo(target) }
    }

    /** To where it was before the finger moved it. */
    fun goBack() = if (isOpen) open() else close()

    /** A quick swipe up only opens it after [least] pixels. */
    fun letGo(velocity: Float, least: Float = 0f) {
        when {
            velocity > FLING -> close()
            velocity < -FLING && (isOpen || place.value * height >= least) -> open()
            // A short pull is enough to change it, whichever way it goes.
            isOpen -> if (place.value < 0.8f) close() else open()
            else -> if (place.value > 0.2f) open() else close()
        }
    }

    companion object {
        const val BELOW = 0f
        const val OPEN = 1f
    }
}

@Composable
fun rememberSheet(): Sheet {
    val open = rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return remember { Sheet(open, scope) }
}

/** Draws this where [sheet] is. */
fun Modifier.follows(sheet: Sheet) = graphicsLayer { translationY = sheet.offset }

/** Up opens the queue in now playing, down closes the queue first and now playing after that. */
@Composable
fun Modifier.dragsNowPlaying(player: Sheet, queue: Sheet): Modifier {
    var moving by remember { mutableStateOf<Sheet?>(null) }
    val least = with(LocalDensity.current) { LEAST_SWIPE.toPx() }
    return swipes(
        Orientation.Vertical,
        above = NEAR_EDGE,
        onStart = { moving = null },
        onCancel = { moving?.goBack() },
        onEnd = { moving?.letGo(it, least) },
    ) { amount ->
        val sheet = moving ?: (if (amount < 0 || queue.isOpen) queue else player).also { moving = it }
        sheet.drag(amount)
    }
}

/** For now playing beside everything else, which has nothing to close but its queue. */
@Composable
fun Modifier.dragsQueue(queue: Sheet): Modifier {
    val least = with(LocalDensity.current) { LEAST_SWIPE.toPx() }
    return swipes(Orientation.Vertical, NEAR_EDGE, onCancel = queue::goBack, onEnd = { queue.letGo(it, least) }, onMove = queue::drag)
}

/** A swipe home often begins a little above the edge. Only the lines about the file are there. */
private val NEAR_EDGE = 40.dp

/** A quick flick opens the queue only if it is more than a twitch. */
private val LEAST_SWIPE = 32.dp

/** Lets a list at its top be pulled further down to close [sheet]. */
@Composable
fun rememberPullToClose(sheet: Sheet): NestedScrollConnection = remember(sheet) {
    object : NestedScrollConnection {
        private var pulling = false

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Once the list is being pulled down, the way back up belongs to the sheet as well.
            if (!pulling || source != NestedScrollSource.UserInput) return Offset.Zero
            sheet.drag(available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
            pulling = true
            sheet.drag(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!pulling) return Velocity.Zero
            pulling = false
            sheet.letGo(available.y)
            return available
        }
    }
}
