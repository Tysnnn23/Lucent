package app.lucent.launcher.home

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.util.lerp

/**
 * Coming home. The icons do not all arrive at once: they land in a wave that starts at the
 * icon of the app that was just left and spreads outwards from it.
 *
 * One spring drives the whole wave; each icon reads it through [waveProgress], later the
 * further away it is. Everything is read while drawing, so the wave recomposes nothing.
 */
@Stable
internal class ReturnWave(
    /** 0 as the screen comes back, 1 once every icon has landed. */
    val progress: () -> Float,
    /** Where the wave starts, in root coordinates. */
    val origin: () -> Offset,
    /** Distance from [origin] at which an icon is the last to land. */
    val reach: () -> Float,
)

/** Share of the wave's run during which the furthest icon has not started yet. */
internal const val WAVE_SPREAD = 0.45f

/** How much larger than life an icon is before it lands. */
private const val WAVE_SCALE = 1.2f

/** An icon is fully opaque once it is this far into its landing. */
private const val WAVE_OPAQUE_AT = 0.55f

/**
 * Progress of one icon's landing for a wave at [progress], [distance] (0 = at the origin,
 * 1 = the furthest away) deciding how late it starts. Every icon is at 0 when the wave starts
 * and at 1 when it ends; past the end the spring's own overshoot is passed through, so the
 * icons settle together.
 */
internal fun waveProgress(progress: Float, distance: Float): Float {
    if (progress >= 1f) return progress
    val delay = distance.coerceIn(0f, 1f) * WAVE_SPREAD
    return ((progress - delay) / (1f - WAVE_SPREAD)).coerceIn(0f, 1f)
}

/** Lands a layer whose icon is centred at [center] (root coordinates) with the wave. */
internal fun GraphicsLayerScope.arrive(wave: ReturnWave, center: Offset) {
    val progress = wave.progress()
    if (progress >= 0.9995f && progress <= 1.0005f) return
    val reach = wave.reach()
    val distance = if (reach > 0f) (center - wave.origin()).getDistance() / reach else 0f
    val landed = waveProgress(progress, distance)
    val scale = lerp(WAVE_SCALE, 1f, landed)
    scaleX *= scale
    scaleY *= scale
    alpha *= (landed / WAVE_OPAQUE_AT).coerceIn(0f, 1f)
}
