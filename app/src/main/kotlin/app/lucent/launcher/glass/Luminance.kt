package app.lucent.launcher.glass

/** Perceptual brightness helpers used to keep glyphs readable on whatever is behind the glass. */
object Luminance {
    /** Rec. 709 relative luminance of ARGB pixels (gamma ignored: a ranking is all we need). */
    fun average(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 0f
        var sum = 0.0
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        return (sum / pixels.size / 255.0).toFloat()
    }

    /**
     * Brightness of each row of a [width] by [height] picture, top to bottom. A wallpaper is
     * rarely as bright at the top as at the bottom; captions are judged against their own row.
     */
    fun rows(pixels: IntArray, width: Int, height: Int): FloatArray {
        require(width > 0 && height > 0 && pixels.size >= width * height) { "picture does not match its size" }
        return FloatArray(height) { y -> average(pixels.copyOfRange(y * width, (y + 1) * width)) }
    }

    /**
     * Brightness of the band of [rows] between two heights given as shares of the picture
     * (0 = top, 1 = bottom). A band thinner than a row takes the row it falls in.
     */
    fun band(rows: FloatArray, from: Float, to: Float): Float {
        if (rows.isEmpty()) return 0f
        val first = (from.coerceIn(0f, 1f) * rows.size).toInt().coerceIn(0, rows.lastIndex)
        val last = (to.coerceIn(0f, 1f) * rows.size).toInt().coerceIn(first, rows.lastIndex)
        var sum = 0f
        for (row in first..last) sum += rows[row]
        return sum / (last - first + 1)
    }

    /** Brightness of a glass surface: the backdrop seen through its tint. */
    fun ofSurface(backdrop: Float, spec: GlassSpec): Float {
        val alpha = spec.tintAlpha.coerceIn(0f, 1f)
        return backdrop * (1f - alpha) + spec.tintLuminance * alpha
    }

    /** True when light glyphs read better than dark ones on a surface this bright. */
    fun prefersLightContent(surface: Float): Boolean = surface < LIGHT_CONTENT_THRESHOLD

    private const val LIGHT_CONTENT_THRESHOLD = 0.6f
}
