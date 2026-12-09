package app.lucent.launcher.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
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

    /** @param style the look to draw the icon in; the app's own by default. */
    fun render(drawable: Drawable, sizePx: Int, density: Density, style: IconStyle = IconStyle()): Result {
        val square = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val squareCanvas = Canvas(square)
        var color = if (drawable is AdaptiveIconDrawable) {
            val drawn = when (style.mode) {
                IconMode.Light -> false

                IconMode.Dark -> drawDark(drawable, squareCanvas, sizePx)

                IconMode.Tinted -> drawMonochrome(drawable, squareCanvas, sizePx, style.tintHue) ||
                    drawTintedGlyph(drawable, squareCanvas, sizePx, style.tintHue)
            }
            if (!drawn) {
                for (layer in listOfNotNull(
                    drawable.background,
                    drawable.foreground,
                )) {
                    drawLayer(layer, squareCanvas, sizePx)
                }
                // An icon that is one whole picture is tinted as a picture.
                if (style.mode == IconMode.Tinted) tintInPlace(square, style.tintHue)
            }
            borderColor(square)
        } else {
            drawLegacy(drawable, squareCanvas, sizePx)
        }
        if (drawable !is AdaptiveIconDrawable && style.mode == IconMode.Tinted) {
            tintInPlace(square, style.tintHue)
            color = borderColor(square)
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

    private fun drawLayer(layer: Drawable, canvas: Canvas, sizePx: Int) {
        val bleed = (sizePx * ADAPTIVE_BLEED).roundToInt()
        layer.setBounds(-bleed, -bleed, sizePx + bleed, sizePx + bleed)
        layer.draw(canvas)
    }

    /** One layer of an adaptive icon on its own, as pixels. */
    private fun layerPixels(layer: Drawable, sizePx: Int): IntArray {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawLayer(layer, Canvas(bitmap), sizePx)
        val pixels = IntArray(sizePx * sizePx)
        bitmap.getPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        bitmap.recycle()
        return pixels
    }

    private fun averageColor(pixels: IntArray): Int {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < 128) continue
            red += (pixel shr 16) and 0xFF
            green += (pixel shr 8) and 0xFF
            blue += pixel and 0xFF
            count++
        }
        if (count == 0) return LegacyIconFit.NEUTRAL_PLATE
        return (0xFF shl 24) or ((red / count).toInt() shl 16) or ((green / count).toInt() shl 8) or
            (blue / count).toInt()
    }

    /**
     * The dark look: the background gives way to a dark plate and the glyph stays, recoloured
     * when it would otherwise vanish. @return false when the icon has no separate glyph (its
     * foreground is the whole picture), in which case nothing was drawn.
     */
    private fun drawDark(icon: AdaptiveIconDrawable, canvas: Canvas, sizePx: Int): Boolean {
        val foreground = icon.foreground ?: return false
        val glyph = layerPixels(foreground, sizePx)
        if (!IconTone.isGlyph(glyph)) return false
        val background = icon.background?.let { averageColor(layerPixels(it, sizePx)) } ?: LegacyIconFit.NEUTRAL_PLATE
        val (top, bottom) = IconTone.darkPlate(background)
        val side = sizePx.toFloat()
        canvas.drawRect(
            0f,
            0f,
            side,
            side,
            Paint().apply { shader = LinearGradient(0f, 0f, 0f, side, top, bottom, Shader.TileMode.CLAMP) },
        )
        val recolour = when (IconTone.classifyGlyph(glyph)) {
            IconTone.Glyph.Keep -> null
            IconTone.Glyph.Whiten -> IconTone.GLYPH_WHITE
            IconTone.Glyph.Colour -> IconTone.glyphColour(background)
        }
        drawGlyph(foreground, canvas, sizePx, recolour)
        return true
    }

    /**
     * The tinted look for an icon that ships a symbol for exactly this purpose: the symbol in
     * a bright shade of the tint, on a plate in its darkest. @return false when it ships none.
     */
    private fun drawMonochrome(icon: AdaptiveIconDrawable, canvas: Canvas, sizePx: Int, hue: Float): Boolean {
        val symbol = icon.monochrome ?: return false
        canvas.drawColor(IconTone.tintShade(IconTone.TINT_PLATE, hue))
        drawGlyph(symbol, canvas, sizePx, IconTone.tintShade(IconTone.GLYPH_SHADE_HIGH, hue))
        return true
    }

    /**
     * The tinted look for an icon without such a symbol but with a glyph of its own: the same
     * plate, and the glyph redrawn in the tint. @return false when the foreground is the
     * whole picture.
     */
    private fun drawTintedGlyph(icon: AdaptiveIconDrawable, canvas: Canvas, sizePx: Int, hue: Float): Boolean {
        val foreground = icon.foreground ?: return false
        val glyph = layerPixels(foreground, sizePx)
        if (!IconTone.isGlyph(glyph)) return false
        IconTone.tintGlyph(glyph, hue)
        canvas.drawColor(IconTone.tintShade(IconTone.TINT_PLATE, hue))
        val tinted = Bitmap.createBitmap(glyph, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(tinted, 0f, 0f, null)
        tinted.recycle()
        return true
    }

    /** Draws [glyph], in a single [colour] if one is given (its shape is kept, its colours are not). */
    private fun drawGlyph(glyph: Drawable, canvas: Canvas, sizePx: Int, colour: Int?) {
        if (colour == null) {
            drawLayer(glyph, canvas, sizePx)
            return
        }
        val stencil = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawLayer(glyph, Canvas(stencil), sizePx)
        canvas.drawBitmap(
            stencil,
            0f,
            0f,
            Paint().apply {
                colorFilter =
                    PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN)
            },
        )
        stencil.recycle()
    }

    private fun tintInPlace(square: Bitmap, hue: Float) {
        val pixels = IntArray(square.width * square.height)
        square.getPixels(pixels, 0, square.width, 0, 0, square.width, square.height)
        IconTone.tint(pixels, hue)
        square.setPixels(pixels, 0, square.width, 0, 0, square.width, square.height)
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
