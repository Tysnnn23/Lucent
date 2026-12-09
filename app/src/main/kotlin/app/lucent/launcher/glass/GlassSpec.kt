package app.lucent.launcher.glass

/**
 * Fully resolved optical parameters for one glass surface. Lengths are in dp so the spec is
 * independent of the screen and can be unit tested.
 */
data class GlassSpec(
    /** True when the surface must not sample live content (static tier or reduced transparency). */
    val static: Boolean,
    val blurRadiusDp: Float,
    val saturation: Float,
    val brightness: Float,
    /** Depth of the refracting bevel, measured inwards from the edge. */
    val refractionHeightDp: Float,
    /** How far the bevel bends the backdrop. */
    val refractionAmountDp: Float,
    /** Luminance of the tint: 1 = white glass, 0 = black glass. */
    val tintLuminance: Float,
    val tintAlpha: Float,
    val highlightAlpha: Float,
    val shadowAlpha: Float,
)

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

/**
 * Maps the user-facing settings to optics.
 *
 * The transparency slider is one continuous axis: at 0 the glass is almost pure refraction
 * (barely any blur or tint, strong bevel), at 1 it is frosted and clearly tinted. Every
 * parameter is monotonic along that axis so the slider never "pops".
 */
fun glassSpec(settings: GlassSettings, quality: GlassQuality, dark: Boolean, role: GlassRole): GlassSpec {
    val t = settings.transparency.coerceIn(0f, 1f)
    val tintLuminance = if (dark) DARK_TINT_LUMINANCE else LIGHT_TINT_LUMINANCE

    if (settings.reduceTransparency) {
        return GlassSpec(
            static = true,
            blurRadiusDp = 0f,
            saturation = 1f,
            brightness = 0f,
            refractionHeightDp = 0f,
            refractionAmountDp = 0f,
            tintLuminance = tintLuminance,
            tintAlpha = REDUCED_TRANSPARENCY_TINT,
            highlightAlpha = 0.35f,
            shadowAlpha = 0.18f,
        )
    }

    val thickness = when (role) {
        GlassRole.Thin -> 0.7f
        GlassRole.Regular -> 1f
        GlassRole.Thick -> 1.25f
    }
    // Text-bearing surfaces need a floor of frosting and tint to stay readable on any wallpaper.
    val legibilityFloor = if (role == GlassRole.Thick) 0.45f else 0f
    val frost = lerp(legibilityFloor, 1f, t)

    val static = quality == GlassQuality.Static
    val refract = quality == GlassQuality.Full

    return GlassSpec(
        static = static,
        blurRadiusDp = if (static) 0f else lerp(MIN_BLUR_DP, MAX_BLUR_DP, frost) * thickness,
        saturation = lerp(1.2f, 1.7f, frost),
        // Dark glass dims what is behind it a little, light glass lifts it.
        brightness = (if (dark) -0.06f else 0.05f) * frost,
        refractionHeightDp = if (refract) lerp(18f, 12f, t) * thickness else 0f,
        refractionAmountDp = if (refract) lerp(34f, 16f, t) * thickness else 0f,
        tintLuminance = tintLuminance,
        // The static tier has no saturation or blur control of its own, so it leans on tint.
        tintAlpha = if (role == GlassRole.Thick) {
            lerp(THICK_MIN_TINT, THICK_MAX_TINT, t)
        } else {
            lerp(MIN_TINT, MAX_TINT, t)
        } + if (static) STATIC_EXTRA_TINT else 0f,
        highlightAlpha = lerp(0.95f, 0.6f, t),
        shadowAlpha = lerp(0.1f, 0.2f, t),
    )
}

private const val DARK_TINT_LUMINANCE = 0.08f
private const val LIGHT_TINT_LUMINANCE = 1f
private const val REDUCED_TRANSPARENCY_TINT = 0.9f
private const val MIN_BLUR_DP = 1.5f
private const val MAX_BLUR_DP = 26f
private const val MIN_TINT = 0.03f
private const val MAX_TINT = 0.58f
private const val THICK_MIN_TINT = 0.42f
private const val THICK_MAX_TINT = 0.72f
private const val STATIC_EXTRA_TINT = 0.12f
