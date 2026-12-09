package app.lucent.launcher.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch

/**
 * Tap target with physical feedback: the content sinks under the finger and springs back on
 * release. The release animation starts from wherever the press animation got to, so a quick
 * tap produces a small dip and a long press a full one.
 */
@Composable
fun Modifier.pressable(
    pressedScale: Float = 0.9f,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val haptics = rememberHaptics()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)

    return this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .semantics {
            role = Role.Button
            onClick {
                currentOnClick()
                true
            }
        }
        .pointerInput(enabled, pressedScale, onLongClick != null) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(pressedScale, LucentSprings.press()) }
                    tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, LucentSprings.snappy()) }
                },
                onLongPress = if (onLongClick != null) {
                    {
                        haptics.longPress()
                        currentOnLongClick?.invoke()
                    }
                } else {
                    null
                },
                onTap = {
                    haptics.tap()
                    currentOnClick()
                },
            )
        }
}
