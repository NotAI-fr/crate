package app.crate.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Where now playing is. It comes up from the bottom, leaves the same way, and leaves over the top to
 * uncover the queue.
 */
class PlayerSheet(open: MutableState<Boolean>, private val scope: CoroutineScope) {
    /** Where it is, or is going. */
    var isOpen by open
        private set

    /** 0 is below the screen, 1 fills it, and 2 is above it. */
    private val place = Animatable(if (isOpen) OPEN else BELOW)

    var height = 1f

    val visible by derivedStateOf { place.value > BELOW && place.value < ABOVE }

    /** Nothing behind it can be seen. */
    val covers by derivedStateOf { place.value == OPEN }
    val leavingUpwards by derivedStateOf { place.value > OPEN && place.value < ABOVE }

    val offset: Float get() = (OPEN - place.value) * height

    fun open() = settle(true, OPEN)

    fun close() = settle(false, BELOW)

    fun leaveUpwards() {
        // From below the screen there is nothing to push up.
        if (place.value < OPEN) close() else settle(false, ABOVE)
    }

    private fun settle(open: Boolean, target: Float) {
        isOpen = open
        scope.launch {
            place.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f))
            if (target == ABOVE) place.snapTo(BELOW)
        }
    }

    fun drag(amount: Float, highest: Float) {
        val target = (place.value - amount / height).coerceIn(BELOW, highest)
        // At once, because several moves can arrive before the next frame.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { place.snapTo(target) }
    }

    fun letGo(velocity: Float, onPushedUp: () -> Unit) {
        val wasOpen = isOpen
        when {
            place.value > OPEN -> if (velocity < -FLING || velocity < FLING && place.value > 1.15f) onPushedUp() else open()
            velocity > FLING -> close()
            velocity < -FLING -> open()
            // A short pull is enough to change it, whichever way it goes.
            wasOpen -> if (place.value < 0.8f) close() else open()
            else -> if (place.value > 0.2f) open() else close()
        }
    }

    companion object {
        const val BELOW = 0f
        const val OPEN = 1f
        const val ABOVE = 2f
    }
}

@Composable
fun rememberPlayerSheet(): PlayerSheet {
    val open = rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return remember { PlayerSheet(open, scope) }
}

/** Dragging this upwards pulls now playing onto the screen. */
fun Modifier.pullsUp(player: PlayerSheet) = composed {
    draggable(
        rememberDraggableState { player.drag(it, highest = PlayerSheet.OPEN) },
        Orientation.Vertical,
        onDragStopped = { player.letGo(it) {} },
    )
}

/** Moves with [player], and with the finger: down to close, up for [onPushedUp]. */
fun Modifier.sheet(player: PlayerSheet, onPushedUp: () -> Unit) = composed {
    graphicsLayer { translationY = player.offset }.draggable(
        rememberDraggableState { player.drag(it, highest = PlayerSheet.ABOVE) },
        Orientation.Vertical,
        onDragStopped = { player.letGo(it, onPushedUp) },
    )
}
