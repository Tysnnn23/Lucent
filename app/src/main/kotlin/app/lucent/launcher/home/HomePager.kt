package app.lucent.launcher.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.rememberHaptics
import kotlin.math.floor
import kotlin.math.roundToInt

/** How much of the finger's travel a page follows once pulled past the first or last page. */
private const val EDGE_RESISTANCE = 0.35f

/**
 * Horizontal pages that follow the finger and land on a spring.
 *
 * [position] is the pager's place in pages (1.5 = halfway between the second and third). A
 * touch stops a moving page where it is, a release hands the finger's velocity to the spring,
 * and a swipe never travels more than one page.
 *
 * Every page is composed once and kept, but only the one or two on screen are placed, and
 * swiping only moves their layers: no page is laid out or redrawn while the finger moves.
 */
@Composable
internal fun HomePager(
    pageCount: Int,
    position: SpringValue,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    page: @Composable (index: Int) -> Unit,
) {
    val haptics = rememberHaptics()
    // Changes only when a page boundary is crossed, so placement is not redone per frame.
    val firstVisible by remember { derivedStateOf { floor(position.value).toInt() } }

    Layout(
        content = { repeat(pageCount) { index -> key(index) { Box { page(index) } } } },
        modifier = modifier.pointerInput(enabled, pageCount) {
            if (!enabled) return@pointerInput
            val lastPage = (pageCount - 1).coerceAtLeast(0)
            val tracker = VelocityTracker()

            fun dragBy(pixels: Float) {
                val overEdge = position.value < 0f || position.value > lastPage
                position.dragBy(-pixels / size.width * if (overEdge) EDGE_RESISTANCE else 1f)
            }

            awaitEachGesture {
                // Seen before the icons see it: a finger landing on a moving page catches the
                // page, it must not also press whatever icon happens to be under it.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val caught = position.isRunning
                if (caught) {
                    position.dragBy(0f)
                    down.consume()
                }
                // Let the rest of the down event pass: by the time it reaches this pager again
                // an icon has claimed it, which would read as "someone else took the gesture".
                awaitPointerEvent(PointerEventPass.Final)
                val startPage = position.value.roundToInt().coerceIn(0, lastPage)
                tracker.resetTracking()
                tracker.addPointerInputChange(down)

                val drag = if (caught) {
                    down
                } else {
                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        change.consume()
                        dragBy(overSlop)
                    }
                }
                if (drag != null) {
                    horizontalDrag(drag.id) { change ->
                        tracker.addPointerInputChange(change)
                        dragBy(change.positionChange().x)
                        change.consume()
                    }
                } else if (!caught) {
                    // A tap, or a vertical gesture: the page never moved.
                    return@awaitEachGesture
                }

                val pagesPerSecond = -tracker.calculateVelocity().x / size.width
                val target = settlePage(position.value, pagesPerSecond, startPage, pageCount)
                if (target != startPage) haptics.tick()
                position.animateTo(target.toFloat(), LucentSprings.page(), initialVelocity = pagesPerSecond)
            }
        },
    ) { measurables, constraints ->
        val fill = constraints.copy(minWidth = constraints.maxWidth, minHeight = constraints.maxHeight)
        val placeables = measurables.map { it.measure(fill) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val first = firstVisible
            for (index in first..first + 1) {
                val placeable = placeables.getOrNull(index) ?: continue
                placeable.placeWithLayer(0, 0) { translationX = (index - position.value) * size.width }
            }
        }
    }
}
