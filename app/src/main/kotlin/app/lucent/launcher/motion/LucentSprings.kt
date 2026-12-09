package app.lucent.launcher.motion

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.PI

/**
 * The single physical model behind every Lucent animation.
 *
 * Springs are described by a *response* (seconds for one undamped oscillation, i.e. how quick
 * the motion feels) and a *damping ratio* (1 = no overshoot). There are deliberately no
 * duration-based or eased animations in the app: springs can be interrupted at any point and
 * retargeted while keeping their current velocity, which is what makes motion follow a finger.
 */
object LucentSprings {
    /** Stiffness of a unit-mass spring whose undamped period is [responseSeconds]. */
    fun stiffness(responseSeconds: Float): Float {
        require(responseSeconds > 0f) { "response must be positive" }
        val angularFrequency = (2.0 * PI / responseSeconds).toFloat()
        return angularFrequency * angularFrequency
    }

    fun <T> of(responseSeconds: Float, dampingRatio: Float, visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio,
        stiffness = stiffness(responseSeconds),
        visibilityThreshold = visibilityThreshold,
    )

    /** Containers that travel: folders opening, panels, page settles. */
    fun <T> default(visibilityThreshold: T? = null): SpringSpec<T> =
        of(DEFAULT_RESPONSE, DEFAULT_DAMPING, visibilityThreshold)

    /** Something opening out of what was tapped, and landing with a visible bounce. */
    fun <T> bouncy(visibilityThreshold: T? = null): SpringSpec<T> =
        of(BOUNCY_RESPONSE, BOUNCY_DAMPING, visibilityThreshold)

    /** Small state changes: toggles, selection thumbs. */
    fun <T> snappy(visibilityThreshold: T? = null): SpringSpec<T> =
        of(SNAPPY_RESPONSE, SNAPPY_DAMPING, visibilityThreshold)

    /** An app opening out of its icon: brisk, with the faintest settle at full size. */
    fun <T> launch(visibilityThreshold: T? = null): SpringSpec<T> =
        of(LAUNCH_RESPONSE, LAUNCH_DAMPING, visibilityThreshold)

    /** A page landing after a swipe: quick, and without overshoot so pages never wobble. */
    fun <T> page(visibilityThreshold: T? = null): SpringSpec<T> = of(PAGE_RESPONSE, PAGE_DAMPING, visibilityThreshold)

    /** Touch-down / touch-up feedback on icons and buttons. */
    fun <T> press(visibilityThreshold: T? = null): SpringSpec<T> =
        of(PRESS_RESPONSE, PRESS_DAMPING, visibilityThreshold)

    /** Large, heavy surfaces settling after a fling or a rubber-band release. */
    fun <T> soft(visibilityThreshold: T? = null): SpringSpec<T> = of(SOFT_RESPONSE, SOFT_DAMPING, visibilityThreshold)

    const val DEFAULT_RESPONSE = 0.42f
    const val DEFAULT_DAMPING = 0.82f
    const val BOUNCY_RESPONSE = 0.44f
    const val BOUNCY_DAMPING = 0.7f
    const val SNAPPY_RESPONSE = 0.28f
    const val SNAPPY_DAMPING = 0.86f
    const val LAUNCH_RESPONSE = 0.34f
    const val LAUNCH_DAMPING = 0.9f
    const val PAGE_RESPONSE = 0.36f
    const val PAGE_DAMPING = 1f
    const val PRESS_RESPONSE = 0.20f
    const val PRESS_DAMPING = 0.72f
    const val SOFT_RESPONSE = 0.62f
    const val SOFT_DAMPING = 0.86f
}
