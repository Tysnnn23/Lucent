package app.lucent.launcher.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange

/** An item found under a finger. */
internal class Touched(
    /** The icon or folder touched; null when it is a widget. */
    val item: HomeItem?,
    /** Centre of its icon or pane, in root coordinates. */
    val center: Offset,
    /** It is an app inside the folder that is open. */
    val inFolder: Boolean = false,
    /** The widget in front of the place touched, when it is one. */
    val widget: HomeWidget? = null,
)

/** What the home screen makes of a finger held still. */
internal enum class HoldAnswer {
    /** Not for the home screen: the gesture goes on as if nothing had been detected. */
    Ignore,

    /** Taken over now: nothing under the finger sees the rest of the gesture. */
    Claim,

    /** Taken over only if the finger travels; a plain release still taps what is under it. */
    Arm,
}

/** What the home screen does with holds and drags. */
internal interface EditGestureHost {
    /** In edit mode a much shorter hold picks an icon up. */
    val editing: Boolean

    fun itemAt(position: Offset): Touched?

    /** A finger has been held still at [position]. */
    fun onHold(position: Offset, touched: Touched?): HoldAnswer

    fun onDragStart(touched: Touched, position: Offset)

    fun onDrag(position: Offset)

    /** @param velocity of the finger at release, pixels per second. */
    fun onDragEnd(velocity: Offset)
}

/** Hold needed to pick an icon up once in edit mode; long enough to tell it from a swipe. */
private const val EDIT_HOLD_MILLIS = 130L

/**
 * Detects holds and the drags that follow them for the whole home screen.
 *
 * It listens ahead of everything else (icons, the pager, the pull to search) without touching
 * the events, and takes the gesture over only once a hold is confirmed. Living on the root, it
 * survives the dragged icon being moved from one page or container to another, which a
 * detector on the icon itself would not.
 */
@Composable
internal fun Modifier.editGestures(enabled: Boolean, host: EditGestureHost): Modifier {
    val current by rememberUpdatedState(host)
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val tracker = VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val holdMillis = if (current.editing) EDIT_HOLD_MILLIS else viewConfiguration.longPressTimeoutMillis
            val interrupted = withTimeoutOrNull(holdMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val travelled = (change.position - down.position).getDistance()
                    if (!change.pressed || change.isConsumed || travelled > viewConfiguration.touchSlop) break
                }
            }
            // Lifted, moved off or taken by something else before the hold was up.
            if (interrupted != null) return@awaitEachGesture

            val touched = current.itemAt(down.position)
            val answer = current.onHold(down.position, touched)
            if (answer == HoldAnswer.Ignore) return@awaitEachGesture

            tracker.resetTracking()
            var claimed = answer == HoldAnswer.Claim
            var dragging = false
            var position = down.position
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (claimed) change.consume()
                if (!change.pressed) break
                position = change.position
                tracker.addPointerInputChange(change)
                val travelled = (position - down.position).getDistance()
                if (!dragging && touched != null && travelled > viewConfiguration.touchSlop) {
                    current.onDragStart(touched, position)
                    dragging = true
                    claimed = true
                    change.consume()
                }
                if (dragging) current.onDrag(position)
            }
            if (dragging) {
                val velocity = tracker.calculateVelocity()
                current.onDragEnd(Offset(velocity.x, velocity.y))
            }
        }
    }
}
