package app.lucent.launcher.glass

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

private val RimWidth = 1.1f.dp
private val HaloWidth = 3.5f.dp
private const val HALO_STRENGTH = 0.16f

// Along the diagonal that runs from the far corner on the left to the far corner on the
// right, the light is at its strongest half way: over the top left and bottom right corners.
private const val FAR_CORNERS = 0.1f
private const val SHOULDER = 0.42f
private val RimStops = floatArrayOf(0f, 0.28f, 0.5f, 0.72f, 1f)

/**
 * The line of light on the edge of a slab: bright where the edge faces the light, at the top
 * left, and where the light leaves the slab, at the bottom right; faint in between.
 *
 * It is drawn along the real outline, so it follows continuous corners exactly, and costs two
 * strokes: cheap enough for every tier.
 */
internal class Rim {
    private var size = Size.Unspecified
    private var alpha = Float.NaN
    private var line: Brush? = null
    private var halo: Brush? = null
    private val matrix = Matrix()

    fun DrawScope.draw(shape: Shape, alpha: Float) {
        if (alpha <= 0f) return
        if (line == null || size != this.size || alpha != this@Rim.alpha) {
            this@Rim.size = this.size
            this@Rim.alpha = alpha
            line = brush(this.size, alpha)
            halo = brush(this.size, alpha * HALO_STRENGTH)
        }
        val path = outlinePath(shape)
        // Strokes straddle the outline; the clip keeps the half that lies on the glass.
        clipPath(path) {
            drawPath(path, halo!!, style = Stroke(width = HaloWidth.toPx() * 2f))
            drawPath(path, line!!, style = Stroke(width = RimWidth.toPx() * 2f))
        }
    }

    private fun brush(size: Size, alpha: Float): Brush {
        val colors = intArrayOf(
            Color.White.copy(alpha = alpha * FAR_CORNERS).toArgb(),
            Color.White.copy(alpha = alpha * SHOULDER).toArgb(),
            Color.White.copy(alpha = alpha).toArgb(),
            Color.White.copy(alpha = alpha * SHOULDER).toArgb(),
            Color.White.copy(alpha = alpha * FAR_CORNERS).toArgb(),
        )
        // Laid out on a unit square, then stretched: the light keeps to the corners whatever
        // the proportions of the slab.
        val gradient = LinearGradient(0f, 1f, 1f, 0f, colors, RimStops, Shader.TileMode.CLAMP)
        matrix.setScale(size.width, size.height)
        gradient.setLocalMatrix(matrix)
        return ShaderBrush(gradient)
    }
}

internal fun DrawScope.outlinePath(shape: Shape): Path =
    when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
