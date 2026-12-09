package app.lucent.launcher.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

/**
 * Normalises any app icon to Lucent's silhouette.
 *
 * Adaptive icons are drawn full-bleed from their layers and cut with the continuous-curvature
 * mask, so every icon has exactly the same size and corner. Icons that bring their own shape
 * are seated by [LegacyIconFit] so that they fill the silhouette too, without a border.
 */
object IconRenderer {
    /**
     * @property color the colour the icon shows at its edge; an opening app's window grows out
     *   of a card of this colour.
     */
    class Result(val bitmap: Bitmap, val color: Int)

    /** Adaptive layers are 108dp for a 72dp visible area: a quarter of the side bleeds out. */
    private const val ADAPTIVE_BLEED = 0.25f

    fun render(drawable: Drawable, sizePx: Int, density: Density): Result {
        val square = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val squareCanvas = Canvas(square)
        val color = if (drawable is AdaptiveIconDrawable) {
            val bleed = (sizePx * ADAPTIVE_BLEED).roundToInt()
            for (layer in listOfNotNull(drawable.background, drawable.foreground)) {
                layer.setBounds(-bleed, -bleed, sizePx + bleed, sizePx + bleed)
                layer.draw(squareCanvas)
            }
            borderColor(square)
        } else {
            drawLegacy(drawable, squareCanvas, sizePx)
        }

        // Drawing the mask path with the icon as its shader gives an anti-aliased edge, which a
        // clip would not.
        val masked = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val path = IconShape.androidPath(sizePx, density)
        val canvas = Canvas(masked)
        canvas.drawPath(path, paint)
        square.recycle()
        drawRim(canvas, path, sizePx, density)
        return Result(masked, color)
    }

    /** Draws a self-shaped icon the way [LegacyIconFit] decides. @return its edge colour. */
    private fun drawLegacy(drawable: Drawable, canvas: Canvas, sizePx: Int): Int {
        val probe = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(probe))
        val pixels = IntArray(sizePx * sizePx)
        probe.getPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        probe.recycle()

        val fit = LegacyIconFit.analyse(pixels, sizePx)
        canvas.drawColor(fit.plate)
        // Re-drawing the drawable at its new bounds (rather than scaling the probe) keeps
        // vector and high-resolution icons sharp.
        drawable.setBounds(fit.left.roundToInt(), fit.top.roundToInt(), fit.right.roundToInt(), fit.bottom.roundToInt())
        drawable.draw(canvas)
        return fit.plate
    }

    /** Average colour along the edge of a full-bleed icon. */
    private fun borderColor(square: Bitmap): Int {
        val size = square.width
        val inset = (size * 0.06f).roundToInt().coerceIn(0, size - 1)
        val far = size - 1 - inset
        val step = (size / 24).coerceAtLeast(1)
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        fun add(pixel: Int) {
            red += (pixel shr 16) and 0xFF
            green += (pixel shr 8) and 0xFF
            blue += pixel and 0xFF
            count++
        }
        for (i in inset..far step step) {
            add(square.getPixel(i, inset))
            add(square.getPixel(i, far))
            add(square.getPixel(inset, i))
            add(square.getPixel(far, i))
        }
        if (count == 0) return LegacyIconFit.NEUTRAL_PLATE
        return (0xFF shl 24) or ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
    }

    /**
     * A hairline of light on the upper-left edge and a fainter one opposite, as on a slab of
     * glass. It is deliberately faint: it must read as a reflection, never as an outline. Baked
     * into the bitmap so that drawing an icon stays a single textured quad.
     */
    private fun drawRim(canvas: Canvas, path: Path, sizePx: Int, density: Density) {
        val side = sizePx.toFloat()
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            // The stroke is centred on the outline; the clip keeps only its inner half.
            strokeWidth = RIM_WIDTH_DP * density.density
            shader = LinearGradient(0f, 0f, side, side, RIM_COLORS, RIM_STOPS, Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
        canvas.save()
        canvas.clipPath(path)
        canvas.drawPath(path, rim)
        canvas.restore()
    }

    private const val RIM_WIDTH_DP = 1.4f
    private val RIM_COLORS = intArrayOf(0x4DFFFFFF, 0x05FFFFFF, 0x03FFFFFF, 0x1FFFFFFF)
    private val RIM_STOPS = floatArrayOf(0f, 0.42f, 0.7f, 1f)
}
