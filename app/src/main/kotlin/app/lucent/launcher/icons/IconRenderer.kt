package app.lucent.launcher.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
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
        Canvas(masked).drawPath(IconShape.androidPath(sizePx, density), paint)
        square.recycle()
        return masked
    }
}
