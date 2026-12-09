package app.lucent.launcher.icons

import kotlin.math.roundToInt

/** The looks icons come in. */
enum class IconMode {
    /** Each icon as its app drew it. */
    Light,

    /** The glyph kept, its background turned dark. */
    Dark,

    /** Every icon drawn in shades of one colour. */
    Tinted,
}

/**
 * How icons are drawn. A value, so that a change of look is simply a different key for every
 * cached icon.
 *
 * @property tintHue the colour of [IconMode.Tinted], in degrees round the colour wheel.
 * @property pack package of the icon pack to take pictures from, or null for the apps' own.
 */
data class IconStyle(
    val mode: IconMode = IconMode.Light,
    val tintHue: Float = DEFAULT_TINT_HUE,
    val pack: String? = null,
) {
    /** Distinguishes renderings: the tint only counts when icons are tinted. */
    val cacheKey: String
        get() = "${mode.name}/${if (mode == IconMode.Tinted) tintHue.roundToInt() else 0}/${pack.orEmpty()}"

    companion object {
        const val DEFAULT_TINT_HUE = 212f

        /** The tint moves in steps: every step redraws every icon, and nobody tells 212° from 213°. */
        const val HUE_STEP = 5f

        fun snapHue(hue: Float): Float = ((hue / HUE_STEP).roundToInt() * HUE_STEP).mod(360f)
    }
}
