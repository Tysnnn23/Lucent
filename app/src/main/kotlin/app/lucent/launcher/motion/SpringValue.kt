package app.lucent.launcher.motion

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A float driven either by a finger or by a spring, never by a clock.
 *
 * Retargeting mid-flight carries the current velocity into the new spring, and a drag can take
 * over at any moment, so every animation built on this is interruptible by construction.
 * Read [value] in layout or draw lambdas (not in composition) to avoid recomposing per frame.
 */
@Stable
class SpringValue(initial: Float, private val scope: CoroutineScope) {
    var value by mutableFloatStateOf(initial)
        private set

    /** Where the value is heading; equals [value] at rest. */
    var target by mutableFloatStateOf(initial)
        private set

    /** Units per second. */
    var velocity = 0f
        private set

    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    fun snapTo(newValue: Float) {
        job?.cancel()
        value = newValue
        target = newValue
        velocity = 0f
    }

    /** Direct manipulation: stops any running spring and moves with the finger. */
    fun dragBy(delta: Float) {
        job?.cancel()
        value += delta
        target = value
    }

    fun animateTo(
        newTarget: Float,
        spec: AnimationSpec<Float> = LucentSprings.default(),
        initialVelocity: Float = velocity,
        onSettled: (() -> Unit)? = null,
    ) {
        job?.cancel()
        target = newTarget
        job = scope.launch {
            animate(
                initialValue = value,
                targetValue = newTarget,
                initialVelocity = initialVelocity,
                animationSpec = spec,
            ) { current, currentVelocity ->
                value = current
                velocity = currentVelocity
            }
            velocity = 0f
            onSettled?.invoke()
        }
    }

    /** Like [animateTo] but suspends until the spring has settled (or is interrupted). */
    suspend fun awaitAnimateTo(newTarget: Float, spec: AnimationSpec<Float> = LucentSprings.default()) {
        job?.cancel()
        target = newTarget
        animate(
            initialValue = value,
            targetValue = newTarget,
            initialVelocity = velocity,
            animationSpec = spec,
        ) { current, currentVelocity ->
            value = current
            velocity = currentVelocity
        }
        velocity = 0f
    }
}

@Composable
fun rememberSpringValue(initial: Float = 0f): SpringValue {
    val scope = rememberCoroutineScope()
    return remember { SpringValue(initial, scope) }
}
