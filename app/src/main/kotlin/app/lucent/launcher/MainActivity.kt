package app.lucent.launcher

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import app.lucent.launcher.glass.FrameMonitor
import app.lucent.launcher.lab.GlassLabScreen
import app.lucent.launcher.lab.LabViewModel
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {
    private val viewModel: LabViewModel by viewModels()
    private lateinit var frameMonitor: FrameMonitor

    /** Emits when Home is pressed while Lucent is already in front. */
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        requestHighestRefreshRate()
        frameMonitor = FrameMonitor(window)
        setContent {
            GlassLabScreen(viewModel = viewModel, frameMonitor = frameMonitor, homePresses = homePresses)
        }
    }

    override fun onStart() {
        super.onStart()
        frameMonitor.start()
        // Apps may have been installed or removed while we were in the background.
        viewModel.refreshApps()
    }

    override fun onStop() {
        frameMonitor.stop()
        viewModel.flush()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val home = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        // Coming back from an app also delivers this intent, but then the screen should be
        // found as it was left; only a press while already in front resets it.
        if (home && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            homePresses.tryEmit(Unit)
        }
    }

    /**
     * Some vendor skins hold third-party apps at 60 or 90 Hz unless they ask for more. Request
     * the fastest mode that keeps the current resolution.
     */
    private fun requestHighestRefreshRate() {
        runCatching {
            val display = display ?: return
            val current = display.mode
            val fastest = display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = fastest.modeId }
        }
    }
}
