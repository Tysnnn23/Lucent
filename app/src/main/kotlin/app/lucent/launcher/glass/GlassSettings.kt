package app.lucent.launcher.glass

/** Rendering tiers, from most to least expensive. */
enum class GlassQuality {
    /** Live backdrop: saturation, blur, edge refraction, specular rim, shadow. */
    Full,

    /** Live backdrop without the refraction shader. */
    NoRefraction,

    /** No per-frame backdrop work: a wallpaper blur computed once is reused everywhere. */
    Static,
    ;

    fun lower(): GlassQuality = entries[(ordinal + 1).coerceAtMost(entries.lastIndex)]

    fun higher(): GlassQuality = entries[(ordinal - 1).coerceAtLeast(0)]
}

/** What the user picked; [Auto] lets the [QualityGovernor] choose from measured frame times. */
enum class QualityMode {
    Auto,
    Full,
    NoRefraction,
    Static,
    ;

    fun fixedQuality(): GlassQuality? = when (this) {
        Auto -> null
        Full -> GlassQuality.Full
        NoRefraction -> GlassQuality.NoRefraction
        Static -> GlassQuality.Static
    }
}

data class GlassSettings(
    /** 0 = ultra clear, 1 = fully tinted. */
    val transparency: Float = DEFAULT_TRANSPARENCY,
    /** Accessibility mode: near-opaque surfaces, no live sampling. */
    val reduceTransparency: Boolean = false,
    val qualityMode: QualityMode = QualityMode.Auto,
) {
    companion object {
        const val DEFAULT_TRANSPARENCY = 0.3f
    }
}

/** How thick a piece of glass is meant to feel. */
enum class GlassRole {
    /** Small controls: round buttons, pills. */
    Thin,

    /** Dock, folder tiles. */
    Regular,

    /** Surfaces that carry text: open folders, menus, sheets. */
    Thick,
}
