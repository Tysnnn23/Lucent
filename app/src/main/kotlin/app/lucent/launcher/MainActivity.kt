package app.lucent.launcher

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.CalendarContract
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
import app.lucent.launcher.home.WidgetSize
import app.lucent.launcher.notifications.Badges
import app.lucent.launcher.system.DefaultHome
import app.lucent.launcher.system.DeviceCare
import app.lucent.launcher.widgets.BindOutcome
import app.lucent.launcher.widgets.WidgetProvider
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

    /** A widget of another app on its way to the page: bound, perhaps being set up. */
    private class PendingWidget(
        val id: Int,
        val provider: WidgetProvider,
        val page: Int,
        val size: WidgetSize,
        // The widget it is stacked on, or null for a place of its own.
        val onto: String?,
    )

    private var pendingWidget: PendingWidget? = null

    private val widgetBind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingWidget ?: return@registerForActivityResult
        if (result.resultCode == RESULT_OK) setUpOrPlace(pending) else dropWidget(pending)
    }

    private val calendarRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.refreshAgenda()
        // Refused for good, the system no longer asks: the app's own page is where it is changed.
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) {
            DeviceCare.open(this, listOf(DeviceCare.appDetails(this)))
        }
    }

    private val positionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.followPosition()
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            DeviceCare.open(this, listOf(DeviceCare.appDetails(this)))
        }
    }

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
                onAddAppWidget = ::addAppWidget,
                onRequestCalendar = { calendarRequest.launch(Manifest.permission.READ_CALENDAR) },
                onRequestPosition = { positionRequest.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                onOpenCalendar = ::openCalendar,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        frameMonitor.start()
        viewModel.appWidgets.startListening()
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
        viewModel.appWidgets.stopListening()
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

    /** Opens the user's calendar app on today. */
    private fun openCalendar() {
        val today = ContentUris.appendId(
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time"),
            System.currentTimeMillis(),
        )
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, today.build())) }
    }

    /**
     * Places another app's widget. The system may first ask the user whether Lucent may show
     * that app's widgets, and the widget may have a set-up screen of its own; it lands on the
     * page only once both have said yes, and its number is given back otherwise.
     */
    private fun addAppWidget(provider: WidgetProvider, page: Int, size: WidgetSize, onto: String?) {
        val widgets = viewModel.appWidgets
        val pending = PendingWidget(widgets.allocate(), provider, page, size, onto)
        pendingWidget = pending
        when (widgets.bind(pending.id, provider)) {
            BindOutcome.Bound -> setUpOrPlace(pending)

            BindOutcome.AskUser ->
                if (runCatching { widgetBind.launch(widgets.bindIntent(pending.id, provider)) }.isFailure) {
                    dropWidget(pending)
                }
        }
    }

    private fun setUpOrPlace(pending: PendingWidget) {
        val widgets = viewModel.appWidgets
        if (widgets.needsSetup(pending.provider) && widgets.startSetup(this, pending.id, REQUEST_WIDGET_SETUP)) return
        placeWidget(pending)
    }

    private fun placeWidget(pending: PendingWidget) {
        pendingWidget = null
        val placed = if (pending.onto != null) {
            viewModel.stackAppWidget(pending.onto, pending.id, pending.provider.key)
        } else {
            viewModel.addAppWidget(pending.page, pending.size, pending.id, pending.provider.key)
        }
        if (!placed) viewModel.appWidgets.release(pending.id)
    }

    private fun dropWidget(pending: PendingWidget) {
        pendingWidget = null
        viewModel.appWidgets.release(pending.id)
    }

    // The widget host starts a widget's set-up screen itself, so its answer comes back here
    // rather than through a result contract.
    @Deprecated("Deprecated in the platform; the widget host offers no other way")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_WIDGET_SETUP) return
        val pending = pendingWidget ?: return
        if (resultCode == RESULT_OK) placeWidget(pending) else dropWidget(pending)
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
        const val REQUEST_WIDGET_SETUP = 4107
    }
}
