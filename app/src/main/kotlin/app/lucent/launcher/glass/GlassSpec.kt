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
    /** Depth of the curved band at the rim, measured inwards from the edge. */
    val refractionHeightDp: Float,
    /** How far that band bends the backdrop. */
    val refractionAmountDp: Float,
    /** How far apart the band throws red and blue, as a share of the bend. */
    val dispersion: Float,
    /** Light caught by the band where it faces the light and where the light leaves. */
    val edgeGlow: Float,
    /** How much the band is darkened between those two places. */
    val edgeShade: Float,
    /** Luminance of the tint: 1 = white glass, 0 = black glass. */
    val tintLuminance: Float,
    val tintAlpha: Float,
    val highlightAlpha: Float,
    val shadowAlpha: Float,
)

/** The same glass with a flat rim: nothing is bent, split, lit or shaded there. */
fun GlassSpec.withoutLens(): GlassSpec =
    copy(refractionHeightDp = 0f, refractionAmountDp = 0f, dispersion = 0f, edgeGlow = 0f, edgeShade = 0f)

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

/**
 * Maps the user-facing settings to optics.
 *
 * The transparency slider is one continuous axis: at 0 the glass is almost pure refraction
 * (barely any blur or tint, strong bevel), at 1 it is frosted and clearly tinted. Every
 * parameter is monotonic along that axis so the slider never "pops".
 *
 * Tint grows slowly at first: over most of the slider the glass stays a clear slab, told from
 * what is behind it by its rim and by how it bends the light, not by a veil of colour.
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
            dispersion = 0f,
            edgeGlow = 0f,
            edgeShade = 0f,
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
    val legibilityFloor = if (role == GlassRole.Thick) 0.5f else 0f
    val frost = lerp(legibilityFloor, 1f, t)
    val veil = t * t

    val static = quality == GlassQuality.Static
    val refract = !static
    val disperse = quality == GlassQuality.Full

    return GlassSpec(
        static = static,
        // A sheet of text is frosted through and through: what is behind it is only colour.
        blurRadiusDp = when {
            static -> 0f
            role == GlassRole.Thick -> lerp(THICK_MIN_BLUR_DP, THICK_MAX_BLUR_DP, t)
            else -> lerp(MIN_BLUR_DP, MAX_BLUR_DP, frost) * thickness
        },
        saturation = if (role == GlassRole.Thick) lerp(1.05f, 1.2f, t) else lerp(1.1f, 1.45f, frost),
        // Dark glass dims what is behind it a little, light glass lifts it.
        brightness = (if (dark) -0.05f else 0.04f) * frost,
        refractionHeightDp = if (refract) lerp(22f, 15f, t) * thickness else 0f,
        refractionAmountDp = if (refract) lerp(30f, 17f, t) * thickness else 0f,
        dispersion = if (disperse) lerp(0.09f, 0.05f, t) else 0f,
        edgeGlow = if (refract) lerp(0.3f, 0.16f, t) else 0f,
        edgeShade = if (refract) lerp(0.3f, 0.14f, t) else 0f,
        tintLuminance = tintLuminance,
        // The static tier has no saturation or blur control of its own, so it leans on tint.
        tintAlpha = (
            if (role == GlassRole.Thick) {
                lerp(THICK_MIN_TINT, THICK_MAX_TINT, t)
            } else {
                lerp(MIN_TINT, MAX_TINT, veil)
            } + if (static) STATIC_EXTRA_TINT else 0f
            ).coerceAtMost(MOST_TINT),
        highlightAlpha = lerp(1f, 0.7f, t),
        shadowAlpha = lerp(0.14f, 0.24f, t),
    )
}

private const val DARK_TINT_LUMINANCE = 0.08f
private const val LIGHT_TINT_LUMINANCE = 1f
private const val REDUCED_TRANSPARENCY_TINT = 0.9f
private const val MIN_BLUR_DP = 1.5f
private const val MAX_BLUR_DP = 24f
private const val MIN_TINT = 0.03f
private const val MAX_TINT = 0.55f
private const val THICK_MIN_TINT = 0.66f
private const val THICK_MAX_TINT = 0.9f
private const val THICK_MIN_BLUR_DP = 26f
private const val THICK_MAX_BLUR_DP = 36f
private const val STATIC_EXTRA_TINT = 0.12f
private const val MOST_TINT = 0.96f
