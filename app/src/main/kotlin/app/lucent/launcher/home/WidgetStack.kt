package app.lucent.launcher.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import kotlin.math.abs
import kotlin.math.roundToInt

/** How much of the finger's travel a stack follows once pulled past its first or last widget. */
private const val STACK_EDGE_RESISTANCE = 0.35f

/**
 * Leafs through a stack of [count] widgets with the finger: up for the next one, down for the
 * one before. [position] is the widget in view, fractional while the finger moves.
 *
 * The gesture is read before what is inside the stack reads it, so that another app's widget
 * cannot keep an upward swipe to itself; a sideways swipe is left to the pages.
 */
internal fun Modifier.leafing(position: SpringValue, count: Int, onLeaf: () -> Unit): Modifier = pointerInput(count) {
    val last = count - 1
    val tracker = VelocityTracker()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val start = position.value.roundToInt().coerceIn(0, last)
        // A finger landing on a moving stack catches it, and presses nothing inside.
        var leafing = position.isRunning
        if (leafing) {
            position.dragBy(0f)
            down.consume()
        }
        var travel = Offset.Zero
        tracker.resetTracking()
        tracker.addPointerInputChange(down)
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            tracker.addPointerInputChange(change)
            val delta = change.positionChange()
            if (!leafing) {
                travel += delta
                val slop = viewConfiguration.touchSlop
                if (abs(travel.x) > slop && abs(travel.x) >= abs(travel.y)) return@awaitEachGesture
                if (abs(travel.y) <= slop) continue
                leafing = true
            }
            change.consume()
            val pastTheEnd = position.value < 0f || position.value > last
            position.dragBy(-delta.y / size.height * if (pastTheEnd) STACK_EDGE_RESISTANCE else 1f)
        }
        if (!leafing) return@awaitEachGesture
        val perSecond = -tracker.calculateVelocity().y / size.height
        val target = settlePage(position.value, perSecond, start, count)
        if (target != start) onLeaf()
        position.animateTo(target.toFloat(), LucentSprings.page(), initialVelocity = perSecond)
    }
}

/** A dot for each widget of a stack down its right edge, the one in view the brightest. */
internal fun Modifier.stackDots(position: SpringValue, count: Int, ink: Color): Modifier = drawWithContent {
    drawContent()
    val gap = 7.dp.toPx()
    val top = size.height / 2f - gap * (count - 1) / 2f
    repeat(count) { index ->
        val inView = (1f - abs(index - position.value)).coerceIn(0f, 1f)
        drawCircle(
            color = ink.copy(alpha = lerp(0.26f, 0.9f, inView)),
            radius = 1.75.dp.toPx(),
            center = Offset(size.width - 7.dp.toPx(), top + index * gap),
        )
    }
}
