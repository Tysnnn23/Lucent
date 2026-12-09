package app.lucent.launcher.motion

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Discreet haptics. Everything goes through the view so the system "touch feedback" setting is
 * honoured and no VIBRATE permission is needed.
 */
class Haptics(private val view: View) {
    /** A tap on something that reacts: icons, buttons. */
    fun tap() = perform(HapticFeedbackConstants.CLOCK_TICK)

    /** A discrete step: a toggle flipping, a segment changing. */
    fun tick() = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        },
    )

    /** A surface finished opening or an action was accepted. */
    fun confirm() = perform(HapticFeedbackConstants.CONFIRM)

    /** Reaching the end of a range. */
    fun limit() = perform(HapticFeedbackConstants.TEXT_HANDLE_MOVE)

    fun longPress() = perform(HapticFeedbackConstants.LONG_PRESS)

    private fun perform(constant: Int) {
        view.performHapticFeedback(constant)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
