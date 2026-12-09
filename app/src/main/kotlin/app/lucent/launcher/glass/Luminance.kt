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

    /** Brightness of a glass surface: the backdrop seen through its tint. */
    fun ofSurface(backdrop: Float, spec: GlassSpec): Float {
        val alpha = spec.tintAlpha.coerceIn(0f, 1f)
        return backdrop * (1f - alpha) + spec.tintLuminance * alpha
    }

    /** True when light glyphs read better than dark ones on a surface this bright. */
    fun prefersLightContent(surface: Float): Boolean = surface < LIGHT_CONTENT_THRESHOLD

    private const val LIGHT_CONTENT_THRESHOLD = 0.6f
}
