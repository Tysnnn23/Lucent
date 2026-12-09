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
 * mask, so every icon has exactly the same size and corner. Legacy icons, which bring their
 * own arbitrary shape, are seated on a neutral plate of that same silhouette.
 */
object IconRenderer {
    /** Adaptive layers are 108dp for a 72dp visible area: a quarter of the side bleeds out. */
    private const val ADAPTIVE_BLEED = 0.25f
    private const val LEGACY_INSET = 0.14f
    private const val LEGACY_PLATE = 0xFFF1F1F4.toInt()

    fun render(drawable: Drawable, sizePx: Int, density: Density): Bitmap {
        val square = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val squareCanvas = Canvas(square)
        if (drawable is AdaptiveIconDrawable) {
            val bleed = (sizePx * ADAPTIVE_BLEED).roundToInt()
            for (layer in listOfNotNull(drawable.background, drawable.foreground)) {
                layer.setBounds(-bleed, -bleed, sizePx + bleed, sizePx + bleed)
                layer.draw(squareCanvas)
            }
        } else {
            squareCanvas.drawColor(LEGACY_PLATE)
            val inset = (sizePx * LEGACY_INSET).roundToInt()
            drawable.setBounds(inset, inset, sizePx - inset, sizePx - inset)
            drawable.draw(squareCanvas)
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
        return masked
    }

    /**
     * A thin specular rim, bright at the top-left and faintly lit again at the bottom-right,
     * which makes the icon read as a slab of glass. It is baked into the bitmap so that drawing
     * an icon stays a single textured quad however many are on screen.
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

    private const val RIM_WIDTH_DP = 2.2f
    private val RIM_COLORS = intArrayOf(0x80FFFFFF.toInt(), 0x0AFFFFFF, 0x05FFFFFF, 0x38FFFFFF)
    private val RIM_STOPS = floatArrayOf(0f, 0.42f, 0.7f, 1f)
}
