package app.lucent.launcher.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.glass
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.motion.rememberSpringValue
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal val DockHeight = 92.dp
internal val DockSideMargin = 12.dp
internal val DockInnerPadding = 14.dp
private val DockShape = RoundedRectangle(34.dp)

internal val IndicatorHeight = 24.dp
private val IndicatorShape = RoundedRectangle(12.dp)
private val DotPitch = 14.dp
private val SearchPillWidth = 104.dp

internal val EditBarHeight = 34.dp
private val EditBarShape = RoundedRectangle(17.dp)

/** How long the dots stay after the pages stop, before the pill reads "Search" again. */
private const val DOTS_LINGER_MILLIS = 900L

private val DotDark = Color(0xFF101014)

/**
 * The pill above the dock. At rest it reads "Search" and opens search; while pages move it
 * shows one dot per page, the current page's being the bright one.
 */
@Composable
internal fun SearchPill(
    pageCount: Int,
    position: SpringValue,
    hide: () -> Float,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    val dots = rememberSpringValue(0f)
    val moving by remember(position) {
        derivedStateOf { abs(position.value - position.value.roundToInt()) > 0.002f }
    }
    LaunchedEffect(moving, pageCount) {
        if (moving && pageCount > 1) {
            dots.animateTo(1f, LucentSprings.snappy())
        } else {
            delay(DOTS_LINGER_MILLIS)
            dots.animateTo(0f, LucentSprings.snappy())
        }
    }
    // Recomposes when the nearest page changes, not on every frame of a swipe.
    val nearest by remember(position, pageCount) {
        derivedStateOf { position.value.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0)) }
    }
    val label = stringResource(R.string.search)
    val description = label + ", " + stringResource(R.string.page_indicator, nearest + 1, pageCount)
    Box(
        modifier = modifier
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.94f, enabled = enabled, onClick = onClick)
            .width(max(SearchPillWidth, DotPitch * (pageCount + 1)))
            .height(IndicatorHeight)
            .glass(
                shape = { IndicatorShape },
                role = GlassRole.Thin,
                // Nothing but wallpaper ever passes behind it.
                source = GlassSource.Wallpaper,
                castShadow = false,
                layerBlock = { alpha = 1f - hide().coerceIn(0f, 1f) },
            )
            .drawBehind {
                val ink = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else DotDark
                val shown = dots.value.coerceIn(0f, 1f)
                if (shown > 0.01f) {
                    val pitch = DotPitch.toPx()
                    val first = (size.width - pitch * (pageCount - 1)) / 2f
                    repeat(pageCount) { index ->
                        val closeness = 1f - abs(index - position.value).coerceAtMost(1f)
                        drawCircle(
                            color = ink.copy(alpha = lerp(0.35f, 1f, closeness) * shown),
                            radius = lerp(2.6f, 3.4f, closeness).dp.toPx(),
                            center = Offset(first + pitch * index, size.height / 2f),
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.graphicsLayer { alpha = 1f - dots.value.coerceIn(0f, 1f) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val ink = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else DotDark
            MagnifierGlyph(color = ink, modifier = Modifier.size(11.dp))
            BasicText(text = label, style = LucentType.caption.copy(color = ink, fontWeight = FontWeight.Medium))
        }
    }
}

/**
 * Edit mode's controls, where the search pill normally is: settings, undo, redo and "done".
 *
 * @param shown 0 hidden, 1 in place.
 */
@Composable
internal fun EditBar(
    shown: () -> Float,
    canUndo: Boolean,
    canRedo: Boolean,
    onSettings: () -> Unit,
    onAddWidget: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    val colors = LocalLucentColors.current
    val ink = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else DotDark
    val layer: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
        val p = shown().coerceIn(0f, 1f)
        val scale = lerp(0.8f, 1f, p)
        alpha = p
        scaleX = scale
        scaleY = scale
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = DockSideMargin).height(EditBarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EditPill(onClick = onSettings, layer = layer) {
            BasicText(stringResource(R.string.edit_settings), style = LucentType.bodyStrong.copy(color = ink))
        }
        val add = stringResource(R.string.widget_add)
        EditPill(onClick = onAddWidget, layer = layer, description = add) { PlusGlyph(color = ink) }
        Box(Modifier.weight(1f))
        val undo = stringResource(R.string.edit_undo)
        EditPill(onClick = onUndo, enabled = canUndo, layer = layer, description = undo) {
            UndoGlyph(color = ink.copy(alpha = if (canUndo) 1f else 0.35f), mirrored = false)
        }
        val redo = stringResource(R.string.edit_redo)
        EditPill(onClick = onRedo, enabled = canRedo, layer = layer, description = redo) {
            UndoGlyph(color = ink.copy(alpha = if (canRedo) 1f else 0.35f), mirrored = true)
        }
        Box(Modifier.weight(1f))
        EditPill(onClick = onDone, layer = layer, tint = colors.accent) {
            BasicText(stringResource(R.string.edit_done), style = LucentType.bodyStrong.copy(color = Color.White))
        }
    }
}

@Composable
private fun EditPill(
    onClick: () -> Unit,
    layer: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit,
    enabled: Boolean = true,
    description: String? = null,
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .pressable(pressedScale = 0.92f, enabled = enabled, onClick = onClick)
            .height(EditBarHeight)
            .glass(
                shape = { EditBarShape },
                role = GlassRole.Thin,
                source = GlassSource.Wallpaper,
                castShadow = false,
                layerBlock = layer,
            )
            .then(if (tint != null) Modifier.drawBehind { drawRect(tint.copy(alpha = 0.86f)) } else Modifier)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun PlusGlyph(color: Color) {
    Box(
        Modifier.size(16.dp).drawBehind {
            val arm = size.minDimension * 0.42f
            val stroke = 2.dp.toPx()
            drawLine(color, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), stroke, StrokeCap.Round)
            drawLine(color, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), stroke, StrokeCap.Round)
        },
    )
}

/** A hooked arrow pointing back; mirrored, it points forward. */
@Composable
private fun UndoGlyph(color: Color, mirrored: Boolean) {
    Box(
        Modifier.size(18.dp).drawBehind {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                // The head.
                moveTo(w * 0.36f, h * 0.12f)
                lineTo(w * 0.12f, h * 0.36f)
                lineTo(w * 0.36f, h * 0.6f)
                // The shaft, hooking round to the right and back underneath.
                moveTo(w * 0.14f, h * 0.36f)
                lineTo(w * 0.58f, h * 0.36f)
                cubicTo(w * 0.98f, h * 0.36f, w * 0.98f, h * 0.88f, w * 0.58f, h * 0.88f)
                lineTo(w * 0.34f, h * 0.88f)
            }
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            scale(scaleX = if (mirrored) -1f else 1f, scaleY = 1f) { drawPath(path, color, style = stroke) }
        },
    )
}

/**
 * The dock: icons spread evenly along a glass bar. Each one travels to its place on a spring
 * when the others make room for it or close ranks after it.
 */
@Composable
internal fun Dock(
    items: List<HomeItem>,
    geometry: DockGeometry,
    editing: Boolean,
    visuals: EditVisuals,
    wave: ReturnWave,
    recede: () -> Float,
    hiddenFolder: () -> String?,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onFolderClick: (HomeItem.Folder, Rect) -> Unit,
    onUninstall: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Box(
        modifier
            .padding(horizontal = DockSideMargin)
            .fillMaxWidth()
            .height(DockHeight)
            .glass(
                shape = { DockShape },
                // The dock bows out while a folder or search has the stage.
                layerBlock = {
                    val p = recede()
                    val scale = lerp(1f, 0.94f, p)
                    alpha = 1f - p
                    scaleX = scale
                    scaleY = scale
                },
            ),
    ) {
        val iconSize = LocalIconSize.current
        val icon = with(density) { iconSize.toPx() }
        items.forEachIndexed { index, item ->
            key(item.key) {
                val center = geometry.slotCenter(index, items.size)
                val placement = rememberPlacement(
                    Offset(
                        (center.x - geometry.left - icon / 2f).roundToInt().toFloat(),
                        ((geometry.height - icon) / 2f).roundToInt().toFloat(),
                    ),
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .requiredSize(iconSize)
                        .graphicsLayer {
                            val at = placement.value
                            translationX = at.x
                            translationY = at.y
                            alpha = if (visuals.airborne() == item.key) 0f else 1f
                            jiggle(visuals, seed = index + 3)
                            arrive(wave, center)
                        },
                ) {
                    ItemIcon(item, editing, hiddenFolder, onLaunch, onFolderClick)
                    if (editing && item is HomeItem.App) UninstallBadge(item.entry, onUninstall)
                    if (!editing) NotificationBadge(item)
                }
            }
        }
    }
}
