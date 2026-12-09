package app.lucent.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.rememberHaptics
import app.lucent.launcher.motion.rememberSpringValue

private val SliderHeight = 36.dp
private val SliderTrackHeight = 6.dp
private val SliderThumbWidth = 38.dp
private val SliderThumbHeight = 24.dp

/**
 * Continuous 0..1 slider. The thumb follows relative finger movement (it does not jump to the
 * touch point) and swells slightly while held.
 */
@Composable
fun LucentSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
) {
    val colors = LocalLucentColors.current
    val haptics = rememberHaptics()
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val thumbScale = rememberSpringValue(1f)

    Box(
        modifier
            .fillMaxWidth()
            .height(SliderHeight)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { target ->
                    latestOnChange(target.coerceIn(0f, 1f))
                    latestOnFinished()
                    true
                }
            }
            .pointerInput(Unit) {
                val travel = size.width - SliderThumbWidth.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    thumbScale.animateTo(1.16f, LucentSprings.press())
                    // Accumulate locally: several pointer events can arrive between recompositions.
                    var dragValue = latestValue
                    var atLimit = dragValue <= 0f || dragValue >= 1f
                    horizontalDrag(down.id) { change ->
                        val delta = change.positionChange().x
                        change.consume()
                        if (travel <= 0f) return@horizontalDrag
                        val next = (dragValue + delta / travel).coerceIn(0f, 1f)
                        if (next == dragValue) return@horizontalDrag
                        dragValue = next
                        val nowAtLimit = next <= 0f || next >= 1f
                        if (nowAtLimit && !atLimit) haptics.limit()
                        atLimit = nowAtLimit
                        latestOnChange(next)
                    }
                    thumbScale.animateTo(1f, LucentSprings.snappy())
                    latestOnFinished()
                }
            }
            .drawBehind {
                val trackHeight = SliderTrackHeight.toPx()
                val thumbWidth = SliderThumbWidth.toPx()
                val thumbHeight = SliderThumbHeight.toPx()
                val centerY = size.height / 2f
                val thumbCenterX = thumbWidth / 2f + (size.width - thumbWidth) * value.coerceIn(0f, 1f)
                val trackRadius = CornerRadius(trackHeight / 2f)

                drawRoundRect(
                    color = colors.controlTrack,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = trackRadius,
                )
                drawRoundRect(
                    color = colors.accent,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(thumbCenterX, trackHeight),
                    cornerRadius = trackRadius,
                )

                val scale = thumbScale.value
                val w = thumbWidth * scale
                val h = thumbHeight * scale
                val thumbRadius = CornerRadius(h / 2f)
                val topLeft = Offset(thumbCenterX - w / 2f, centerY - h / 2f)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.16f),
                    topLeft = topLeft + Offset(0f, 1.5.dp.toPx()),
                    size = Size(w, h),
                    cornerRadius = thumbRadius,
                )
                drawRoundRect(
                    color = colors.controlThumb,
                    topLeft = topLeft,
                    size = Size(w, h),
                    cornerRadius = thumbRadius,
                )
            },
    )
}

private val SwitchWidth = 52.dp
private val SwitchHeight = 32.dp

@Composable
fun LucentSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalLucentColors.current
    val haptics = rememberHaptics()
    val fraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = LucentSprings.snappy(),
        label = "switch",
    )
    Box(
        modifier
            .size(SwitchWidth, SwitchHeight)
            .toggleable(
                value = checked,
                interactionSource = null,
                indication = null,
                role = Role.Switch,
                onValueChange = {
                    haptics.tick()
                    onCheckedChange(it)
                },
            )
            .drawBehind {
                // The spring may overshoot; colours must not.
                val f = fraction.coerceIn(0f, 1f)
                val radius = CornerRadius(size.height / 2f)
                drawRoundRect(color = lerp(colors.controlTrack, colors.accent, f), cornerRadius = radius)
                val inset = 3.dp.toPx()
                val diameter = size.height - inset * 2f
                val x = inset + (size.width - inset * 2f - diameter) * fraction
                drawCircle(
                    color = Color.Black.copy(alpha = 0.14f),
                    radius = diameter / 2f,
                    center = Offset(x + diameter / 2f, size.height / 2f + 1.dp.toPx()),
                )
                drawCircle(
                    color = colors.controlThumb,
                    radius = diameter / 2f,
                    center = Offset(x + diameter / 2f, size.height / 2f),
                )
            },
    )
}

private val SegmentedHeight = 36.dp

/** Mutually exclusive options with a selection pill that springs between them. */
@Composable
fun LucentSegmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalLucentColors.current
    val haptics = rememberHaptics()
    val position by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = LucentSprings.snappy(),
        label = "segment",
    )
    Row(
        modifier
            .fillMaxWidth()
            .height(SegmentedHeight)
            .drawBehind {
                drawRoundRect(color = colors.controlTrack, cornerRadius = CornerRadius(size.height / 2f))
                if (options.isEmpty()) return@drawBehind
                val inset = 3.dp.toPx()
                val segment = (size.width - inset * 2f) / options.size
                val pillHeight = size.height - inset * 2f
                drawRoundRect(
                    color = colors.controlThumb.copy(alpha = 0.28f),
                    topLeft = Offset(inset + segment * position, inset),
                    size = Size(segment, pillHeight),
                    cornerRadius = CornerRadius(pillHeight / 2f),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(
                        selected = index == selectedIndex,
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = {
                            if (index != selectedIndex) {
                                haptics.tick()
                                onSelect(index)
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = label,
                    style = LucentType.caption.copy(
                        color = if (index == selectedIndex) colors.onGlass else colors.onGlassMuted,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
