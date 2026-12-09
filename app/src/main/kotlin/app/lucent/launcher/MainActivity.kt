package app.lucent.launcher

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.lucent.launcher.glass.FrameMonitor
import app.lucent.launcher.home.DeviceStatus
import app.lucent.launcher.home.HomeScreen
import app.lucent.launcher.home.HomeViewModel
import app.lucent.launcher.notifications.Badges
import app.lucent.launcher.system.DefaultHome
import app.lucent.launcher.system.DeviceCare
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    // Built with this activity's own application. The platform's default factory keeps the
    // first application it ever saw, which is the same thing on a phone but not in tests.
    private val viewModel: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel(application) } }
    }
    private lateinit var frameMonitor: FrameMonitor

    /** Emits when Home is pressed while Lucent is already in front. */
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits every time the home screen comes back to the front. */
    private val resumes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val device = MutableStateFlow(DeviceStatus())
    private var roleRequestedAt = 0L

    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshDevice()
        // Some vendor skins close the system dialog at once without asking anything. Take the
        // user to the settings page where the home app is chosen instead of leaving them stuck.
        val closedAtOnce = SystemClock.elapsedRealtime() - roleRequestedAt < ROLE_DIALOG_MIN_MILLIS
        if (!device.value.isDefaultHome && closedAtOnce) openHomeSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        requestHighestRefreshRate()
        frameMonitor = FrameMonitor(window)
        setContent {
            HomeScreen(
                viewModel = viewModel,
                frameMonitor = frameMonitor,
                homePresses = homePresses,
                resumes = resumes,
                device = device,
                onRequestDefaultHome = ::requestDefaultHome,
                onOpenBattery = { DeviceCare.open(this, DeviceCare.batteryIntents(this)) },
                onOpenStartup = { DeviceCare.open(this, DeviceCare.startupIntents(this)) },
                onOpenBadgeAccess = { DeviceCare.open(this, Badges.accessIntents(this)) },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        frameMonitor.start()
        frameMonitor.markReturn()
        // Apps may have been installed or removed while we were in the background.
        viewModel.refreshApps()
    }

    override fun onResume() {
        super.onResume()
        refreshDevice()
        resumes.tryEmit(Unit)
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

    /** Looked at again on every return: the user may just have come back from the system's settings. */
    private fun refreshDevice() {
        device.value = DeviceStatus(
            isDefaultHome = DefaultHome.isDefault(this),
            batteryUnrestricted = DeviceCare.isBatteryUnrestricted(this),
            isMagicOs = DeviceCare.isMagicOs(),
            badgeAccess = Badges.hasAccess(this),
        )
    }

    private fun requestDefaultHome() {
        val request = DefaultHome.requestIntent(this)
        roleRequestedAt = SystemClock.elapsedRealtime()
        if (request == null || runCatching { roleRequest.launch(request) }.isFailure) openHomeSettings()
    }

    private fun openHomeSettings() {
        DefaultHome.settingsIntents().firstOrNull { intent -> runCatching { startActivity(intent) }.isSuccess }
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
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = fastest.modeId
                // Asked both ways: some skins honour only one of the two hints.
                preferredRefreshRate = fastest.refreshRate
            }
        }
    }

    private companion object {
        const val ROLE_DIALOG_MIN_MILLIS = 500L
    }
}
