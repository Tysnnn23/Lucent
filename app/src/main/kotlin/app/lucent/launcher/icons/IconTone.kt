package app.lucent.launcher.icons

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The colour work behind the dark and tinted looks, on plain ARGB integers so that it can be
 * reasoned about, and tested, without a screen.
 */
object IconTone {
    /** What to do with the glyph of an icon whose background has been turned dark. */
    enum class Glyph {
        /** It has colours of its own: it is left alone. */
        Keep,

        /** It was dark on a light background: on a dark one it must become light. */
        Whiten,

        /** It was white on a coloured background: it takes that colour, which would otherwise be lost. */
        Colour,
    }

    const val GLYPH_WHITE = 0xFFF2F2F7.toInt()

    /** Brightness of the plate tinted icons sit on, and of the symbols drawn on it. */
    const val TINT_PLATE = 0.04f
    const val GLYPH_SHADE_HIGH = 0.94f
    private const val GLYPH_SHADE_LOW = 0.55f

    private const val MIN_GLYPH_COVERAGE = 0.01f
    private const val MAX_GLYPH_COVERAGE = 0.9f

    /** A glyph whose brightness varies less than this is one flat shape. */
    private const val FLAT_GLYPH_RANGE = 0.08f

    /**
     * Redraws [pixels] in shades of [hue]: the darker a pixel was, the darker its shade, from a
     * near-black plate to a bright, lightly coloured highlight. Transparency is kept.
     */
    fun tint(pixels: IntArray, hue: Float) {
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = pixel ushr 24
            if (alpha == 0) continue
            pixels[i] = (alpha shl 24) or (tintShade(luminance(pixel), hue) and 0xFFFFFF)
        }
    }

    /**
     * Redraws a glyph (transparent where there is nothing) in the bright shades of [hue], for
     * a dark plate: its own lights and darks are kept as a gentle relief, and turned over when
     * the glyph was a dark one, so that it never sinks into the plate.
     */
    fun tintGlyph(pixels: IntArray, hue: Float) {
        var low = 1f
        var high = 0f
        var sum = 0f
        var count = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < 128) continue
            val l = luminance(pixel)
            low = minOf(low, l)
            high = maxOf(high, l)
            sum += l
            count++
        }
        if (count == 0) return
        val range = high - low
        val flat = range < FLAT_GLYPH_RANGE
        val invert = classifyGlyph(pixels) == Glyph.Whiten
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = pixel ushr 24
            if (alpha == 0) continue
            var t = if (flat) 1f else ((luminance(pixel) - low) / range).coerceIn(0f, 1f)
            if (invert && !flat) t = 1f - t
            pixels[i] =
                (alpha shl 24) or
                (tintShade(GLYPH_SHADE_LOW + (GLYPH_SHADE_HIGH - GLYPH_SHADE_LOW) * t, hue) and 0xFFFFFF)
        }
    }

    /** The shade of [hue] that stands for a brightness of [luminance] (0..1). */
    fun tintShade(luminance: Float, hue: Float): Int {
        val l = luminance.coerceIn(0f, 1f)
        // Brightness is bent towards the dark: icons then sit on dark plates, as tinted icons
        // should, instead of turning into pale tiles.
        val value = 0.1f + 0.9f * l.pow(1.6f)
        val saturation = 0.78f - 0.48f * l
        return hsv(hue, saturation, value)
    }

    /** The top and bottom colours of the plate a dark icon sits on, with a breath of [background]'s hue. */
    fun darkPlate(background: Int): Pair<Int, Int> {
        val (hue, saturation, _) = toHsv(background)
        val tinge = (saturation * 0.45f).coerceAtMost(0.3f)
        return hsv(hue, tinge, 0.21f) to hsv(hue, tinge, 0.1f)
    }

    /** The colour a white glyph takes on a dark plate: [background]'s own, made bright enough to read. */
    fun glyphColour(background: Int): Int {
        val (hue, saturation, value) = toHsv(background)
        // A grey or near-white background has no colour to hand on.
        if (saturation < 0.18f) return GLYPH_WHITE
        return hsv(hue, saturation.coerceIn(0.45f, 0.8f), value.coerceAtLeast(0.92f))
    }

    /**
     * Decides how the glyph in [pixels] (the foreground layer on its own, transparent where
     * there is nothing) survives on a dark plate.
     */
    fun classifyGlyph(pixels: IntArray): Glyph {
        var count = 0
        var brightness = 0f
        var colourful = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < 128) continue
            count++
            brightness += luminance(pixel)
            if (toHsv(pixel).second > 0.25f) colourful++
        }
        if (count == 0) return Glyph.Keep
        // A glyph with colours of its own is a picture, not a symbol.
        if (colourful > count * 0.15f) return Glyph.Keep
        val mean = brightness / count
        return when {
            mean > 0.75f -> Glyph.Colour
            mean < 0.35f -> Glyph.Whiten
            else -> Glyph.Keep
        }
    }

    /**
     * Whether a foreground layer is a glyph standing on its background: neither the whole
     * picture, nor a mere veil with nothing solid in it.
     */
    fun isGlyph(pixels: IntArray): Boolean = coverage(pixels) in MIN_GLYPH_COVERAGE..MAX_GLYPH_COVERAGE

    /** Share of [pixels] that is opaque. */
    fun coverage(pixels: IntArray): Float =
        if (pixels.isEmpty()) 0f else pixels.count { it ushr 24 >= 128 }.toFloat() / pixels.size

    fun luminance(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
    }

    /** Hue in degrees, saturation and value 0..1. */
    fun toHsv(pixel: Int): Triple<Float, Float, Float> {
        val r = ((pixel shr 16) and 0xFF) / 255f
        val g = ((pixel shr 8) and 0xFF) / 255f
        val b = (pixel and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta < 1e-5f -> 0f
            max == r -> 60f * (((g - b) / delta).mod(6f))
            max == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        return Triple(hue, if (max <= 0f) 0f else delta / max, max)
    }

    /** An opaque colour from a hue in degrees and a saturation and value of 0..1. */
    fun hsv(hue: Float, saturation: Float, value: Float): Int {
        val h = hue.mod(360f) / 60f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val chroma = v * s
        val x = chroma * (1f - abs(h.mod(2f) - 1f))
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(chroma, x, 0f)
            1 -> Triple(x, chroma, 0f)
            2 -> Triple(0f, chroma, x)
            3 -> Triple(0f, x, chroma)
            4 -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }
        val m = v - chroma
        fun channel(c: Float) = ((c + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
