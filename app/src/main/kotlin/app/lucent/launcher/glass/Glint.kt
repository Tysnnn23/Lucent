package app.lucent.launcher.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// A reflection that answers the hand: a patch of light on the rim of the glass that slides
// along it as the phone is tilted, with a fainter twin on the opposite edge, as on a real
// slab. It is meant to be noticed once and then forgotten, hence the low figures.
private const val RIM_ALPHA = 0.5f
private const val TWIN_STRENGTH = 0.4f
private const val SHEEN_ALPHA = 0.05f
private val RimWidth = 1.2f.dp
private val MinReach = 70.dp
private val MaxReach = 210.dp

/** Where on a surface of [width] by [height] the light falls for a [tilt] of -1..1 each way. */
internal fun glintCenter(tilt: Offset, width: Float, height: Float): Offset = Offset(
    x = width * (0.5f + 0.5f * tilt.x.coerceIn(-1f, 1f)),
    // Held upright the light sits on the top edge; it comes down the sides as the phone is laid flat.
    y = height * (0.5f * tilt.y.coerceIn(-1f, 1f)).coerceAtLeast(0f),
)

/**
 * Draws the tilt reflection over a glass surface, under its content.
 *
 * The reflection has a layer of its own. When the light moves, that layer alone is drawn
 * again; the glass under it, with its blur, is left exactly as it was.
 */
internal fun Modifier.glint(environment: GlassEnvironment, shape: () -> Shape): Modifier = this
    .graphicsLayer { }
    .drawWithContent {
        if (environment.glints) drawGlint(shape(), environment.tilt())
        drawContent()
    }

internal fun DrawScope.drawGlint(shape: Shape, tilt: Offset) {
    val path = when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
    val reach = (size.maxDimension * 0.45f).coerceIn(MinReach.toPx(), MaxReach.toPx())
    val light = glintCenter(tilt, size.width, size.height)
    val twin = Offset(size.width - light.x, size.height - light.y)
    // The stroke straddles the outline; the clip keeps the half that is on the glass.
    val rim = Stroke(width = RimWidth.toPx() * 2f)
    clipPath(path) {
        drawPath(path, lightBrush(light, reach, SHEEN_ALPHA))
        drawPath(path, lightBrush(light, reach, RIM_ALPHA), style = rim)
        drawPath(path, lightBrush(twin, reach, RIM_ALPHA * TWIN_STRENGTH), style = rim)
    }
}

private fun lightBrush(center: Offset, reach: Float, alpha: Float): Brush = Brush.radialGradient(
    0f to Color.White.copy(alpha = alpha),
    0.5f to Color.White.copy(alpha = alpha * 0.3f),
    1f to Color.Transparent,
    center = center,
    radius = reach,
)
