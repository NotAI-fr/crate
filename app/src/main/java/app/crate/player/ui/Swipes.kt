package app.crate.player.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

/**
 * Like Android's own draggable, but it leaves alone what was meant for something else:
 * - A finger that starts at the bottom edge, where Android's swipe home begins. [above] is how much room
 *   is left free on top of what Android itself claims there, for swipes that begin a little too high.
 * - A finger that moves more across than along [direction].
 *
 * It also tells a finger that let go ([onEnd]) from a touch that Android took over ([onCancel]).
 */
@Composable
fun Modifier.swipes(
    direction: Orientation,
    above: Dp = 0.dp,
    onStart: () -> Unit = {},
    onCancel: () -> Unit,
    onEnd: (velocity: Float) -> Unit,
    onMove: (amount: Float) -> Unit,
): Modifier {
    val density = LocalDensity.current
    val edge by rememberUpdatedState(WindowInsets.mandatorySystemGestures.getBottom(density) + with(density) { above.toPx() })
    val start by rememberUpdatedState(onStart)
    val cancel by rememberUpdatedState(onCancel)
    val end by rememberUpdatedState(onEnd)
    val move by rememberUpdatedState(onMove)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }

    fun along(offset: Offset) = if (direction == Orientation.Vertical) offset.y else offset.x
    fun across(offset: Offset) = if (direction == Orientation.Vertical) offset.x else offset.y

    return onPlaced { place[0] = it }.pointerInput(direction) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val here = place[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
            if (here.localToRoot(down.position).y > here.findRootCoordinates().size.height - edge) return@awaitEachGesture

            val tracker = VelocityTracker()
            // Added up from the steps, because what is being swiped may move along with the finger.
            var moved = Offset.Zero
            tracker.addPosition(down.uptimeMillis, moved)
            var swiping = false
            try {
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    // Something inside this wants the touch, or Android took it over.
                    if (finger.isConsumed) break
                    val step = finger.positionChange()
                    moved += step
                    tracker.addPosition(finger.uptimeMillis, moved)
                    if (finger.changedToUpIgnoreConsumed()) {
                        if (swiping) {
                            swiping = false
                            finger.consume()
                            val fastest = viewConfiguration.maximumFlingVelocity
                            end(along(tracker.calculateVelocity().let { Offset(it.x, it.y) }).coerceIn(-fastest, fastest))
                        }
                        break
                    }
                    if (swiping) {
                        move(along(step))
                    } else {
                        val slop = viewConfiguration.touchSlop
                        val far = along(moved)
                        if (abs(far) <= slop && abs(across(moved)) <= slop) continue
                        if (abs(far) <= abs(across(moved))) break
                        swiping = true
                        start()
                        move(far - slop * far.sign)
                    }
                    finger.consume()
                }
            } finally {
                if (swiping) cancel()
            }
        }
    }
}
