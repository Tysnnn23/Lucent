package app.lucent.launcher.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.FrameMonitor
import app.lucent.launcher.glass.GlassQuality
import app.lucent.launcher.glass.ProvideGlass
import app.lucent.launcher.glass.rememberGlassEnvironment
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.IconPackInfo
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.icons.LocalAppRepository
import app.lucent.launcher.icons.LocalIconStyle
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.TiltSensor
import app.lucent.launcher.motion.rememberHaptics
import app.lucent.launcher.motion.rememberSpringValue
import app.lucent.launcher.notifications.Badges
import app.lucent.launcher.ui.DarkLucentColors
import app.lucent.launcher.ui.LightLucentColors
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.wallpaper.Parallax
import app.lucent.launcher.wallpaper.WallpaperLayer
import app.lucent.launcher.weather.PositionStatus
import app.lucent.launcher.widgets.WidgetProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PageTopPadding = 10.dp

/** Extra room above the first row while the frame meter is shown. */
private val FrameMeterRoom = 44.dp
private val PageSidePadding = 14.dp

private val DockBottomGap = 10.dp
private val IndicatorGap = 8.dp

/** Finger travel that fully opens search when the home screen is pulled down. */
private val SearchPullDistance = 180.dp

/** How far the pages step back behind an open folder, search or a menu. */
private const val RECEDED_SCALE = 0.94f

// Opening an app: a card grows out of the icon (see LaunchCard) while the home screen dives
// towards it; coming back, the home screen surfaces again on the same spring.
private const val DIVE_SCALE = 1.18f
private const val DIVE_WALLPAPER_SCALE = 1.06f
private const val ARRIVAL_DIVE = 0.5f
private const val LAUNCH_GRACE_MILLIS = 1200L

/** Share of the screen's diagonal the return wave crosses before the last icon lands. */
private const val WAVE_REACH = 0.8f

private const val STRESS_TIME_SCALE = 8f
private const val METER_REFRESH_MILLIS = 500L

// Dragging an icon.
private val TouchSlack = 10.dp
private val EdgeWidth = 30.dp
private val MergeRadius = 24.dp
private const val LIFT_SCALE = 1.16f
private const val HALO_SCALE = 1.3f

/** A dropped icon that never reports having landed is put down anyway after this long. */
private const val LANDING_TIMEOUT_MILLIS = 1200L

/**
 * The home screen: pages of apps and folders over the wallpaper, a glass dock, search, and an
 * edit mode in which everything can be rearranged by hand.
 *
 * @param homePresses Home pressed while the screen is already in front.
 * @param resumes the screen came back to the front (from an app, from recents).
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    frameMonitor: FrameMonitor,
    homePresses: Flow<Unit>,
    resumes: Flow<Unit>,
    device: StateFlow<DeviceStatus>,
    onRequestDefaultHome: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenStartup: () -> Unit,
    onOpenBadgeAccess: () -> Unit,
    onAddAppWidget: (WidgetProvider, Int, WidgetSize, String?) -> Unit,
    onRequestCalendar: () -> Unit,
    onRequestPosition: () -> Unit,
    onOpenCalendar: () -> Unit,
) {
    // Stored settings load in a few milliseconds; until then the window stays black rather
    // than showing glass with the wrong look.
    val settings = viewModel.settings.collectAsStateWithLifecycle().value ?: return
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val wallpaperImage by viewModel.wallpaperImage.collectAsStateWithLifecycle()
    val report by frameMonitor.report.collectAsStateWithLifecycle()
    val deviceStatus by device.collectAsStateWithLifecycle()
    val defaultHome = deviceStatus.isDefaultHome
    val dark = isSystemInDarkTheme()
    // A fixed tier applies at once; in Auto the governor's measured choice is used.
    val quality = settings.glass.qualityMode.fixedQuality() ?: report.quality
    val glass = rememberGlassEnvironment(settings.glass, quality, dark)
    val view = LocalView.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focusManager = LocalFocusManager.current
    val haptics by rememberUpdatedState(rememberHaptics())

    SideEffect {
        glass.settings = settings.glass
        glass.quality = quality
        glass.dark = dark
        frameMonitor.mode = settings.glass.qualityMode
    }

    val folder = rememberSpringValue(0f)
    val panel = rememberSpringValue(0f)
    val prompt = rememberSpringValue(0f)
    val pagePosition = rememberSpringValue(0f)
    val dive = rememberSpringValue(ARRIVAL_DIVE)
    val search = rememberSpringValue(0f)
    val card = rememberSpringValue(0f)
    val menu = rememberSpringValue(0f)
    val edit = rememberSpringValue(0f)
    val sheet = rememberSpringValue(0f)
    val picker = rememberSpringValue(0f)
    // The widget the next pick is stacked on; null when it gets a place of its own.
    var stackOnto by rememberSaveable { mutableStateOf<String?>(null) }
    val places = rememberSpringValue(0f)
    val concealer = rememberSpringValue(0f)
    val takeover = rememberSpringValue(0f)
    val stressOffset = rememberSpringValue(0f)
    var cardLaunch by remember { mutableStateOf<CardLaunch?>(null) }
    // Coming back: the icons land in a wave that starts where the app was opened from.
    val arrival = rememberSpringValue(0f)
    var waveOrigin by remember { mutableStateOf(Offset.Unspecified) }
    var wasStopped by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<MenuTarget?>(null) }
    var divePivot by remember { mutableStateOf(Offset.Unspecified) }
    var launches by remember { mutableIntStateOf(0) }
    var openFolderKey by remember { mutableStateOf<String?>(null) }
    // An app being carried about inside the open folder, with the order shown meanwhile.
    var folderDrag by remember { mutableStateOf<FolderDrag?>(null) }
    var lastFolder by remember { mutableStateOf<HomeItem.Folder?>(null) }
    var folderTile by remember { mutableStateOf(Rect.Zero) }
    // The folder stays up until its spring has settled: closing, it dips a little smaller than
    // its icon and comes back, and that last bounce must not be cut short.
    val folderVisible by remember {
        derivedStateOf { folder.value > 0.002f || folder.target > 0f || folder.isRunning }
    }
    val panelVisible by remember { derivedStateOf { panel.value > 0.002f || panel.target > 0f } }
    val promptVisible by remember { derivedStateOf { prompt.value > 0.002f || prompt.target > 0f } }
    var setupStep by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    val searchVisible by remember { derivedStateOf { search.value > 0.002f || search.target > 0f } }
    val cardVisible by remember { derivedStateOf { card.value > 0.002f || card.target > 0f } }
    val menuVisible by remember { derivedStateOf { menu.value > 0.002f || menu.target > 0f } }
    val editVisible by remember { derivedStateOf { edit.value > 0.002f || edit.target > 0f } }
    val sheetVisible by remember { derivedStateOf { sheet.value > 0.002f || sheet.target > 0f } }
    val pickerVisible by remember { derivedStateOf { picker.value > 0.002f || picker.target > 0f } }
    val placesVisible by remember { derivedStateOf { places.value > 0.002f || places.target > 0f } }
    val concealerVisible by remember { derivedStateOf { concealer.value > 0.002f || concealer.target > 0f } }
    val takeoverVisible by remember { derivedStateOf { takeover.value > 0.002f || takeover.target > 0f } }
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    // What other apps offer is read when the picker opens: apps come and go.
    var widgetProviders by remember { mutableStateOf(emptyList<WidgetProvider>()) }
    LaunchedEffect(pickerVisible) {
        if (pickerVisible) widgetProviders = withContext(Dispatchers.Default) { viewModel.appWidgets.providers() }
    }
    val badgeCounts by Badges.counts.collectAsStateWithLifecycle()
    val hasWeatherWidget = layout.bands.values.any { band -> band.any { it.kind == WidgetKind.Weather } }
    // While the home screen is in front and shows the weather, it is kept less than half an
    // hour old. Away from the screen nothing is fetched.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(settings.weatherPlace, hasWeatherWidget) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                // Where the phone is first, when the weather follows it; then the weather there.
                viewModel.refreshPosition()
                viewModel.refreshWeather()
                delay(WEATHER_CHECK_MILLIS)
            }
        }
    }
    val agenda by viewModel.agenda.collectAsStateWithLifecycle()
    val positionStatus by viewModel.position.collectAsStateWithLifecycle()
    // The user asked, from the sheet, for the weather to follow the phone; the sheet stays
    // until the phone has said where it is, so that a failure is read where it was asked.
    var awaitingPosition by remember { mutableStateOf(false) }
    val hasCalendarWidget = layout.bands.values.any { band -> band.any { it.kind == WidgetKind.Calendar } }
    // The calendar is read on every return, and now and then while the home screen stays in
    // front: an event added in the calendar app is there when the user comes back.
    LaunchedEffect(hasCalendarWidget) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.refreshAgenda()
                delay(WEATHER_CHECK_MILLIS)
            }
        }
    }
    val library by viewModel.library.collectAsStateWithLifecycle()
    val installedApps by viewModel.apps.collectAsStateWithLifecycle()
    // The shelf of the library that is open, and where on screen it opened from.
    var openShelf by remember { mutableStateOf<String?>(null) }
    var shelfOrigin by remember { mutableStateOf(Rect.Zero) }
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val iconSize = settings.grid.iconSize.dp.dp
    val showLabels = settings.grid.showLabels
    val iconPx = with(density) { iconSize.roundToPx() }
    val iconStyle = settings.icons
    var stress by rememberSaveable { mutableStateOf(false) }
    val wallpaperTime = remember { mutableFloatStateOf(0f) }

    // The icon in the air: where its centre is, how far it is lifted, how far it has sunk
    // into the folder it was dropped on.
    val dragX = rememberSpringValue(0f)
    val dragY = rememberSpringValue(0f)
    val lift = rememberSpringValue(0f)
    val sink = rememberSpringValue(0f)
    val halo = rememberSpringValue(0f)
    var haloCenter by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    val editTime = remember { mutableFloatStateOf(0f) }
    var pageCount by remember { mutableIntStateOf(1) }
    // Turns one page for something carried to a side of the screen; false at the last one.
    val turnPage = remember {
        { direction: Int ->
            val current = pagePosition.target.roundToInt()
            val target = (current + direction).coerceIn(0, pageCount - 1)
            if (target != current) {
                pagePosition.animateTo(target.toFloat(), LucentSprings.page())
                haptics.tick()
            }
            target != current
        }
    }
    val session = remember { EditSession(newFolderId = viewModel::newFolderId, turnPage = turnPage) }
    // A widget being carried to another place, with the arrangement shown meanwhile.
    var widgetDrag by remember { mutableStateOf<WidgetDrag?>(null) }
    val visuals = remember {
        EditVisuals(strength = { edit.value }, time = { editTime.floatValue }, airborne = { session.dragged?.key })
    }
    // Where the light falls on the glass; it follows the hand on a soft spring.
    val tiltX = rememberSpringValue(0f)
    val tiltY = rememberSpringValue(0f)
    val tiltSensor = remember { TiltSensor(view.context.applicationContext) }
    val reflections = settings.motion.tiltReflections &&
        tiltSensor.available &&
        !settings.glass.reduceTransparency &&
        quality != GlassQuality.Static
    SideEffect {
        glass.tilt = { Offset(tiltX.value, tiltY.value) }
        glass.glints = reflections
    }
    // The sensor is listened to only while the home screen is in front.
    LifecycleResumeEffect(reflections) {
        if (reflections) {
            tiltSensor.start { x, y ->
                tiltX.animateTo(x, LucentSprings.soft())
                tiltY.animateTo(y, LucentSprings.soft())
            }
        }
        onPauseOrDispose { tiltSensor.stop() }
    }

    // The wallpaper is centred on the middle page; when a page is added or removed it finds
    // its new centre on a spring rather than jumping there.
    val parallaxCenter = rememberSpringValue((layout.pages.size - 1) / 2f)
    var parallaxAnchored by remember { mutableStateOf(false) }
    LaunchedEffect(layout.pages.size, layout.apps.isEmpty()) {
        val center = (layout.pages.size - 1) / 2f
        // Until the apps are known there is no middle page to speak of.
        if (parallaxAnchored) parallaxCenter.animateTo(center) else parallaxCenter.snapTo(center)
        if (layout.apps.isNotEmpty()) parallaxAnchored = true
    }
    val parallax by rememberUpdatedState(settings.motion.parallax)

    val wave = remember {
        ReturnWave(
            progress = { arrival.value },
            origin = {
                val root = glass.rootSize
                waveOrigin.takeIf { it.isSpecified } ?: Offset(root.width / 2f, root.height / 2f)
            },
            reach = {
                val root = glass.rootSize
                hypot(root.width.toFloat(), root.height.toFloat()) * WAVE_REACH
            },
        )
    }
    // While an icon is in the air the screen shows the layout with room made for it.
    val shown = widgetDrag?.preview ?: session.preview ?: layout
    val liveFolder = openFolderKey?.let { key -> (layout.dock + layout.items).firstOrNull { it.key == key } }
        as? HomeItem.Folder
    SideEffect { if (liveFolder != null) lastFolder = liveFolder }

    val closeFolder = {
        // Leaving the name field keeps what was typed in it.
        focusManager.clearFocus()
        if (folder.target > 0f || folder.value > 0.002f) folder.animateTo(0f, LucentSprings.default())
    }
    val openFolderAt = { item: HomeItem.Folder, bounds: Rect ->
        openFolderKey = item.key
        lastFolder = item
        folderTile = bounds
        haptics.tap()
        folder.animateTo(1f, LucentSprings.bouncy())
    }
    val closePanel = { panel.animateTo(0f, LucentSprings.snappy()) }
    val finishSetup = { viewModel.update { it.copy(onboardingDone = true) } }
    val closeSearch = { search.animateTo(0f) }
    val closeMenu = { menu.animateTo(0f, LucentSprings.snappy()) }
    val closeSheet = { if (sheet.target > 0f) sheet.animateTo(0f, LucentSprings.snappy()) }
    val closePicker = { if (picker.target > 0f) picker.animateTo(0f, LucentSprings.snappy()) }
    val closePlaces = { if (places.target > 0f) places.animateTo(0f, LucentSprings.snappy()) }
    LaunchedEffect(positionStatus) {
        if (awaitingPosition && positionStatus == PositionStatus.Following) {
            awaitingPosition = false
            haptics.confirm()
            closePlaces()
        }
    }
    val closeConcealer = { if (concealer.target > 0f) concealer.animateTo(0f, LucentSprings.snappy()) }
    val closeTakeover = {
        if (takeover.target > 0f) {
            takeover.animateTo(0f, LucentSprings.snappy())
            viewModel.dismissTakeover()
        }
    }
    val openPanel = { panel.animateTo(1f) }
    val startEditing = {
        if (!session.editing) {
            session.editing = true
            edit.animateTo(1f)
        }
    }
    val stopEditing = {
        if (session.editing) {
            session.editing = false
            edit.animateTo(0f)
            viewModel.endEditing()
        }
    }
    // The opening is played here, by the home screen, on its own spring: a card in the icon's
    // colour grows out of the icon and the app fades in over it.
    val playOpening: (AppEntry, Rect?, LaunchOrigin) -> Unit = { app, bounds, from ->
        cardLaunch = CardLaunch(bounds, viewModel.repository.cachedIcon(app, iconPx, iconStyle), app.key, from)
        divePivot = bounds?.center ?: Offset.Unspecified
        card.snapTo(0f)
        card.animateTo(1f, LucentSprings.launch())
        dive.animateTo(1f, LucentSprings.launch())
        launches++
    }
    val launchFrom: (AppEntry, Rect?, LaunchOrigin) -> Unit = { app, bounds, from ->
        if (viewModel.launch(app, view, bounds?.toAndroidRect())) playOpening(app, bounds, from)
    }
    val launch: (AppEntry, Rect?) -> Unit = { app, bounds -> launchFrom(app, bounds, LaunchOrigin.Page) }

    // The screen settles into place when it first appears and every time it comes back.
    LaunchedEffect(Unit) {
        dive.animateTo(0f, LucentSprings.soft())
        arrival.animateTo(1f, LucentSprings.soft())
    }
    // Once the app covers the screen the card has done its job. The screen is then left as its
    // return must find it, icons not yet landed, so that the very first frame shown on the
    // way back is already the start of the return and never a finished home screen.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        card.snapTo(0f)
        search.snapTo(0f)
        menu.snapTo(0f)
        arrival.snapTo(0f)
        wasStopped = true
    }
    // A launch that never takes the screen (refused, or a dialog-sized window) must not leave
    // the card up: it shrinks back into its icon.
    LaunchedEffect(launches) {
        if (launches == 0) return@LaunchedEffect
        delay(LAUNCH_GRACE_MILLIS)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            card.animateTo(0f)
            dive.animateTo(0f)
        }
    }

    // The setup shows itself once, unprompted; afterwards it is run again from the settings.
    val settingUp = !settings.onboardingDone
    LaunchedEffect(settingUp) {
        if (settingUp) setupStep = OnboardingStep.Welcome
        prompt.animateTo(if (settingUp) 1f else 0f)
    }

    // A home screen is the bottom of the back stack: Back only ever closes what is open.
    BackHandler(enabled = true) {
        when {
            // Back goes one step back in the setup; it never leaves it by accident.
            prompt.target > 0f -> setupStep = setupStep.previous()

            places.target > 0f -> closePlaces()

            concealer.target > 0f -> closeConcealer()

            takeover.target > 0f -> closeTakeover()

            panel.target > 0f -> closePanel()

            picker.target > 0f -> closePicker()

            menu.target > 0f -> closeMenu()

            search.target > 0f -> closeSearch()

            sheet.target > 0f -> closeSheet()

            folder.target > 0f -> closeFolder()

            session.editing -> stopEditing()
        }
    }
    LaunchedEffect(homePresses) {
        homePresses.collect {
            val somethingOpen = panel.target > 0f ||
                places.target > 0f ||
                concealer.target > 0f ||
                takeover.target > 0f ||
                folder.target > 0f ||
                search.target > 0f ||
                menu.target > 0f ||
                sheet.target > 0f ||
                session.editing
            if (somethingOpen) {
                closePanel()
                closePlaces()
                closeConcealer()
                closePicker()
                closeSheet()
                closeFolder()
                closeSearch()
                closeMenu()
                stopEditing()
            } else {
                // Home on the home screen leads back to the first page.
                pagePosition.animateTo(0f, LucentSprings.page())
            }
        }
    }

    // A folder that no longer exists (its last app was dragged out) cannot stay open.
    LaunchedEffect(liveFolder == null) {
        if (liveFolder == null && folder.target > 0f) folder.animateTo(0f)
    }

    // Stress test: content sweeps behind the glass and the wallpaper animates, so every glass
    // surface has to re-sample and re-blur on every frame.
    LaunchedEffect(stress) {
        if (!stress) {
            stressOffset.animateTo(0f, LucentSprings.soft())
            return@LaunchedEffect
        }
        val travel = with(density) { 150.dp.toPx() }
        launch {
            val base = wallpaperTime.floatValue
            val start = withFrameNanos { it }
            while (true) {
                withFrameNanos { wallpaperTime.floatValue = base + (it - start) / 1e9f * STRESS_TIME_SCALE }
            }
        }
        var direction = 1f
        while (true) {
            stressOffset.awaitAnimateTo(
                direction * travel,
                LucentSprings.of(responseSeconds = 1.6f, dampingRatio = 1f),
            )
            direction = -direction
        }
    }

    // Lets the meter fall back to "idle" when no frames are being produced.
    val showFrameMeter = settings.showFrameMeter
    LaunchedEffect(showFrameMeter) {
        while (showFrameMeter) {
            delay(METER_REFRESH_MILLIS)
            frameMonitor.refresh()
        }
    }

    // The clock of the shiver; it runs on until the shiver has died down.
    LaunchedEffect(editVisible) {
        if (!editVisible) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { editTime.floatValue = (it - start) / 1e9f }
    }

    // A dropped icon whose landing was interrupted must not stay hidden.
    val landing = session.dragged != null && !session.held
    LaunchedEffect(landing) {
        if (landing) {
            delay(LANDING_TIMEOUT_MILLIS)
            session.finish()
        }
    }

    // Render every icon in the background as soon as the app list is known, so no page ever
    // has to wait for its icons the first time it is swiped in.
    LaunchedEffect(installedApps, iconPx, iconStyle) {
        // What is on the pages first: that is what is looked at first.
        (layout.apps + installedApps).forEach { viewModel.repository.icon(it, iconPx, density, iconStyle) }
    }

    // Looked up when the panel opens: a pack may have been installed since the last time.
    var iconPacks by remember { mutableStateOf(emptyList<IconPackInfo>()) }
    LaunchedEffect(panelVisible) {
        if (panelVisible) iconPacks = viewModel.repository.iconPacks()
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.importWallpaper(uri)
    }

    // Zooms a full-screen layer towards the icon that was tapped.
    val diveLayer: GraphicsLayerScope.() -> Unit = {
        val amount = dive.value
        val pivot = divePivot
        if (abs(amount) > 0.0005f) {
            val scale = lerp(1f, DIVE_SCALE, amount)
            if (pivot.isSpecified && size.width > 0f && size.height > 0f) {
                transformOrigin = TransformOrigin(pivot.x / size.width, pivot.y / size.height)
            }
            scaleX *= scale
            scaleY *= scale
        }
    }

    val pullPx = with(density) { SearchPullDistance.toPx() }

    // What pushes the pages back: an open folder, shelf, search or menu, whichever is further along.
    val recede: () -> Float = {
        max(max(folder.value, search.value), max(menu.value, sheet.value)).coerceIn(0f, 1f)
    }

    ProvideGlass(glass) {
        CompositionLocalProvider(
            LocalLucentColors provides if (dark) DarkLucentColors else LightLucentColors,
            LocalAppRepository provides viewModel.repository,
            LocalIconSize provides iconSize,
            LocalIconStyle provides iconStyle,
            LocalWeather provides weather.copy(place = settings.weatherPlace),
            LocalAgenda provides agenda,
            LocalBadges provides if (settings.showBadges) badgeCounts else NoBadges,
            LocalAppWidgets provides viewModel.appWidgets,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { glass.rootSize = it }) {
                val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val pageTop = topInset + PageTopPadding + if (settings.showFrameMeter) FrameMeterRoom else 0.dp
                // Pages stop above the indicator and the dock: nothing scrolls under them, so
                // their glass does not have to be re-blurred while pages move.
                val pageBottom = bottomInset + DockBottomGap + DockHeight + IndicatorGap * 2 + IndicatorHeight
                val rows = rowsThatFit((maxHeight - pageTop - pageBottom).value, rowPitch(iconSize, showLabels).value)
                val columns = settings.grid.columns
                val screen = remember(
                    maxWidth, maxHeight, pageTop, pageBottom, rows, columns, iconSize, showLabels, density,
                ) {
                    with(density) {
                        val grid = GridGeometry(
                            top = pageTop.toPx(),
                            width = maxWidth.toPx(),
                            height = (maxHeight - pageTop - pageBottom).toPx(),
                            sidePadding = PageSidePadding.toPx(),
                            columns = columns,
                            rows = rows,
                            iconSize = iconSize.toPx(),
                            contentHeight = cellContentHeight(iconSize, showLabels).toPx(),
                        )
                        val dock = DockGeometry(
                            left = DockSideMargin.toPx(),
                            top = (maxHeight - bottomInset - DockBottomGap - DockHeight).toPx(),
                            width = (maxWidth - DockSideMargin * 2).toPx(),
                            height = DockHeight.toPx(),
                            sidePadding = DockInnerPadding.toPx(),
                            iconSize = iconSize.toPx(),
                        )
                        HomeGeometry(grid, dock, edgeWidth = EdgeWidth.toPx(), innerRadius = MergeRadius.toPx())
                    }
                }
                val pageShape = remember(columns, rows) { PageShape(columns, rows) }
                LaunchedEffect(pageShape) { viewModel.setPageShape(pageShape) }

                // Edit mode always offers one more, empty page to drop things on.
                val pages = remember(shown.pages, session.editing) {
                    if (session.editing && shown.pages.last().isNotEmpty()) {
                        shown.pages + listOf(emptyList())
                    } else {
                        shown.pages
                    }
                }
                SideEffect { pageCount = pages.size }
                val page = pagePosition.target.roundToInt().coerceIn(0, pages.lastIndex)
                // The page in view may give its first rows to widgets: its icons start below them.
                val bandRows = WidgetBand.rows(shown.widgetsOn(page), rows)
                val geometry = remember(screen, bandRows) { screen.below(bandRows) }
                val grid = geometry.grid
                // The app library is the page after the last one. It is not something to arrange,
                // so it steps aside while the pages are being edited.
                val libraryPage = if (session.editing) -1 else pages.size
                val pagerPages = pages.size + if (session.editing) 0 else 1
                val onLibrary = libraryPage >= 0 && pagePosition.target.roundToInt() == libraryPage

                LaunchedEffect(pagerPages) {
                    if (pagePosition.target > pagerPages - 1) {
                        pagePosition.animateTo((pagerPages - 1).toFloat(), LucentSprings.page())
                    }
                }

                /** Centre of [key]'s icon if it is in the dock or on the page in view. */
                fun centerOf(layout: HomeLayout, key: String): Offset? {
                    val slot = layout.dock.indexOfFirst { it.key == key }
                    if (slot >= 0) return geometry.dock.slotCenter(slot, layout.dock.size)
                    val index = layout.pages.getOrNull(page)?.indexOfFirst { it.key == key } ?: -1
                    return if (index >= 0) grid.iconCenter(index) else null
                }

                // Where the app that was opened lives now: in the folder it was opened from if
                // that is still open, else its icon, or the folder holding it, on this screen.
                val homeOf by rememberUpdatedState { opened: CardLaunch ->
                    val stillThere = when (opened.from) {
                        LaunchOrigin.Page -> false
                        LaunchOrigin.Folder -> folder.target > 0f
                        LaunchOrigin.Library -> onLibrary
                    }
                    if (stillThere) {
                        opened.bounds
                    } else {
                        (layout.dock + layout.items)
                            .firstOrNull { item -> item.apps().any { it.key == opened.key } }
                            ?.let { centerOf(layout, it.key) }
                            ?.let { Rect(it, iconPx / 2f) }
                    }
                }
                LaunchedEffect(resumes) {
                    resumes.collect {
                        if (!wasStopped) {
                            // Only a dialog was in front: nothing went away, nothing returns.
                            card.snapTo(0f)
                            dive.animateTo(0f)
                            arrival.animateTo(1f)
                            return@collect
                        }
                        wasStopped = false
                        val opened = cardLaunch
                        val home = opened?.let { homeOf(it) }
                        cardLaunch = null
                        waveOrigin = home?.center ?: Offset.Unspecified
                        arrival.snapTo(0f)
                        arrival.animateTo(1f)
                        if (opened != null && home != null) {
                            // The system animates the app's window away; underneath, the card
                            // it grew from folds back into its icon.
                            cardLaunch = CardLaunch(home, opened.icon, opened.key, opened.from)
                            divePivot = home.center
                            card.snapTo(1f)
                            card.animateTo(0f, LucentSprings.launch())
                        } else {
                            card.snapTo(0f)
                        }
                        dive.animateTo(0f)
                    }
                }

                // While an icon is held, what it is over is read once per frame: dwell times
                // then run even when the finger is perfectly still.
                LaunchedEffect(session.held, geometry) {
                    while (session.held) {
                        withFrameNanos { nanos ->
                            val current = pagePosition.target.roundToInt()
                            val hit = geometry.hit(Offset(dragX.value, dragY.value), current, session.dockSlots)
                            session.hover(hit, nanos / 1_000_000)
                        }
                    }
                }
                val mergeTarget = session.mergeTarget
                LaunchedEffect(mergeTarget) {
                    val center = mergeTarget?.let { centerOf(shown, it) }
                    if (center != null) {
                        haloCenter = center
                        haptics.tick()
                        halo.animateTo(1f, LucentSprings.snappy())
                    } else {
                        halo.animateTo(0f, LucentSprings.snappy())
                    }
                }

                val slack = with(density) { TouchSlack.toPx() }
                val widgetGap = with(density) { WidgetGap.toPx() }
                val widgetMarks = with(density) { WidgetMarkReach.toPx() }
                // While a widget is held, where it would go is read once per frame, like an
                // icon's: before the place the finger is before, on the page in view.
                LaunchedEffect(widgetDrag?.held == true, screen, pageShape) {
                    var pending: Pair<Int, Int>? = null
                    var pendingSince = 0L
                    var applied: Pair<Int, Int>? = null
                    var edgeSince = 0L
                    while (widgetDrag?.held == true) {
                        withFrameNanos { nanos ->
                            val carried = widgetDrag ?: return@withFrameNanos
                            val now = nanos / 1_000_000
                            val finger = Offset(dragX.value - grab.x, dragY.value - grab.y)
                            val side = when {
                                finger.x < screen.edgeWidth -> -1
                                finger.x > screen.grid.width - screen.edgeWidth -> 1
                                else -> 0
                            }
                            if (side != 0) {
                                // Held at a side of the screen, it asks for the next page.
                                if (edgeSince == 0L) edgeSince = now
                                if (now - edgeSince >= EditSession.EDGE_DWELL_MILLIS && turnPage(side)) edgeSince = now
                                pending = null
                                return@withFrameNanos
                            }
                            edgeSince = 0L
                            val current = pagePosition.target.roundToInt()
                            val band = carried.preview.widgetsOn(current)
                            val places = BandGeometry.of(screen.grid, band, widgetGap)
                            val others = WidgetBand.slots(band).filter { it.front.id != carried.id }
                            val target = current to WidgetBand.insertionIndex(
                                others,
                                places.columnsAt(finger.x),
                                places.rowsAt(finger.y - screen.grid.top),
                            )
                            if (target != pending) {
                                pending = target
                                pendingSince = now
                            }
                            if (now - pendingSince < EditSession.REORDER_DWELL_MILLIS || target == applied) {
                                return@withFrameNanos
                            }
                            applied = target
                            // Always from the arrangement it was picked up in, so that icons a
                            // page gave up on the way come back when the widget moves on.
                            val moved = carried.original.moveWidget(carried.id, target.first, target.second, pageShape)
                            if (moved != null && moved != carried.preview) {
                                widgetDrag = carried.copy(preview = moved)
                                haptics.tick()
                            }
                        }
                    }
                }
                val host = object : EditGestureHost {
                    override val editing: Boolean get() = session.editing

                    override fun itemAt(position: Offset): Touched? {
                        val open = liveFolder
                        if (folderVisible) {
                            if (open == null || folder.value < 0.9f) return null
                            val (index, center) = folderAppAt(position, glass.rootSize, open.apps.size, density)
                                ?: return null
                            return Touched(HomeItem.App(open.apps[index]), center, inFolder = true)
                        }
                        // While arranging, a widget is picked up by its pane, away from its marks.
                        val band = shown.widgetsOn(page)
                        if (session.editing && band.isNotEmpty() && abs(pagePosition.value - page) <= 0.05f) {
                            val top = Offset(0f, screen.grid.top)
                            val places = BandGeometry.of(screen.grid, band, widgetGap)
                            places.slotAt(WidgetBand.slots(band), position - top, widgetMarks)?.let { slot ->
                                return Touched(null, places.rect(slot).center + top, widget = slot.front)
                            }
                        }
                        geometry.dock.iconAt(position, shown.dock.size, slack)?.let { slot ->
                            return Touched(shown.dock[slot], geometry.dock.slotCenter(slot, shown.dock.size))
                        }
                        // The library's icons answer for themselves: they are not arranged.
                        if (onLibrary) return null
                        // A page still on its way has no icon to pick up yet.
                        if (abs(pagePosition.value - page) > 0.05f) return null
                        val index = grid.iconAt(position, slack) ?: return null
                        val item = pages[page].getOrNull(index) ?: return null
                        return Touched(item, grid.iconCenter(index))
                    }

                    override fun onHold(position: Offset, touched: Touched?): HoldAnswer {
                        val busy = session.dragged != null || folderDrag != null || widgetDrag != null
                        if (menu.target > 0f || busy || stress) {
                            return HoldAnswer.Ignore
                        }
                        // In edit mode an icon follows the finger as soon as it moves, and a
                        // tap still reaches whatever was tapped.
                        if (session.editing) return if (touched != null) HoldAnswer.Arm else HoldAnswer.Ignore
                        if (touched == null) {
                            // Holding the wallpaper itself starts editing; the library has
                            // nothing to edit, and its icons take their own holds.
                            if (folderVisible || onLibrary) return HoldAnswer.Ignore
                            haptics.longPress()
                            startEditing()
                            return HoldAnswer.Claim
                        }
                        haptics.longPress()
                        when (val item = touched.item) {
                            is HomeItem.App -> {
                                menuTarget = MenuTarget(item.entry, Rect(touched.center, iconPx / 2f))
                                menu.animateTo(1f)
                            }

                            is HomeItem.Folder -> startEditing()

                            // A widget is only ever touched this way while arranging.
                            null -> Unit
                        }
                        return HoldAnswer.Claim
                    }

                    override fun onDragStart(touched: Touched, position: Offset) {
                        closeMenu()
                        startEditing()
                        val open = liveFolder as? HomeItem.Folder
                        val app = (touched.item as? HomeItem.App)?.entry
                        val item = touched.item
                        if (touched.widget != null) {
                            widgetDrag = WidgetDrag(touched.widget.id, layout, layout, held = true)
                        } else if (touched.inFolder && open != null && app != null) {
                            // Inside the folder it is only put in another place; the pages
                            // come into it when it is carried out of the panel.
                            folderDrag = FolderDrag(open.id, app, open.apps, held = true)
                        } else if (item != null) {
                            if (touched.inFolder) closeFolder()
                            session.begin(item, layout, pageShape)
                        } else {
                            return
                        }
                        grab = touched.center - position
                        dragX.snapTo(touched.center.x)
                        dragY.snapTo(touched.center.y)
                        sink.snapTo(0f)
                        lift.animateTo(1f, LucentSprings.snappy())
                        haptics.tick()
                    }

                    override fun onDrag(position: Offset) {
                        dragX.snapTo(position.x + grab.x)
                        dragY.snapTo(position.y + grab.y)
                        val moving = folderDrag?.takeIf { it.held } ?: return
                        val panel = folderPanelRect(glass.rootSize, density)
                        if (!panel.inflate(slack).contains(position)) {
                            // Carried out of the folder: from here on, an icon over the pages.
                            folderDrag = null
                            closeFolder()
                            session.begin(HomeItem.App(moving.app), layout, pageShape)
                            return
                        }
                        val from = moving.order.indexOfFirst { it.key == moving.app.key }
                        val to = folderSlotNear(
                            Offset(dragX.value, dragY.value),
                            glass.rootSize,
                            moving.order.size,
                            density,
                        )
                        if (from >= 0 && to != from) {
                            folderDrag =
                                moving.copy(order = moving.order.toMutableList().apply { add(to, removeAt(from)) })
                            haptics.tick()
                        }
                    }

                    override fun onDragEnd(velocity: Offset) {
                        val carried = widgetDrag
                        if (carried != null) {
                            if (carried.preview != carried.original) {
                                viewModel.commitLayout(carried.preview)
                                haptics.confirm()
                            }
                            // It flies on from the finger's own speed to the place it now has.
                            val band = carried.preview.widgetsOn(page)
                            val home = WidgetBand.slots(band).firstOrNull { it.front.id == carried.id }?.let { slot ->
                                BandGeometry.of(screen.grid, band, widgetGap).rect(slot).center +
                                    Offset(0f, screen.grid.top)
                            }
                            if (home == null) {
                                widgetDrag = null
                            } else {
                                widgetDrag = carried.copy(held = false)
                                dragX.animateTo(home.x, initialVelocity = velocity.x)
                                dragY.animateTo(home.y, initialVelocity = velocity.y, onSettled = { widgetDrag = null })
                            }
                            return
                        }
                        val moving = folderDrag
                        if (moving != null) {
                            if (viewModel.reorderFolder(moving.folderId, moving.order.map { it.key })) haptics.confirm()
                            folderDrag = moving.copy(held = false)
                            lift.animateTo(0f)
                            val place = moving.order.indexOfFirst { it.key == moving.app.key }.coerceAtLeast(0)
                            val home = folderSlotCenter(place, glass.rootSize, density)
                            dragX.animateTo(home.x, initialVelocity = velocity.x)
                            dragY.animateTo(home.y, initialVelocity = velocity.y, onSettled = { folderDrag = null })
                            return
                        }
                        val item = session.dragged ?: return
                        val drop = session.drop()
                        if (drop.changed) {
                            viewModel.commitLayout(drop.layout)
                            haptics.confirm()
                        }
                        lift.animateTo(0f)
                        if (drop.into != null) sink.animateTo(1f)
                        // The icon flies on from the finger's own speed to where it now lives.
                        val home = centerOf(drop.layout, drop.into ?: item.key)
                        if (home == null) {
                            session.finish()
                        } else {
                            dragX.animateTo(home.x, initialVelocity = velocity.x)
                            dragY.animateTo(home.y, initialVelocity = velocity.y, onSettled = { session.finish() })
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        .editGestures(
                            enabled =
                                !panelVisible && !searchVisible && !promptVisible && !sheetVisible && !pickerVisible &&
                                    !placesVisible && !concealerVisible && !takeoverVisible,
                            host = host,
                        ),
                ) {
                    // Everything in this box is what floating glass (dock, open folder, panel) sees.
                    Box(Modifier.fillMaxSize().layerBackdrop(glass.contentBackdrop)) {
                        WallpaperLayer(
                            wallpaper = settings.wallpaper,
                            image = wallpaperImage,
                            time = { wallpaperTime.floatValue },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val scale = lerp(1f, DIVE_WALLPAPER_SCALE, dive.value.coerceAtLeast(0f))
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .layerBackdrop(glass.wallpaperBackdrop),
                            bleed = if (parallax) Parallax.MAX_DP.dp else 0.dp,
                            drift = {
                                if (parallax) {
                                    translationX =
                                        Parallax.offsetDp(pagePosition.value, parallaxCenter.value).dp.toPx()
                                }
                            },
                        )
                        MergeHalo(progress = halo, center = { haloCenter })
                        Receding(
                            amount = recede,
                            blur = { !glass.useStaticBackdrop },
                            transform = {
                                // An open folder, search or a menu takes the stage: the pages
                                // step back while they dim and go out of focus.
                                val receded = lerp(1f, RECEDED_SCALE, recede())
                                translationY = stressOffset.value
                                scaleX = receded
                                scaleY = receded
                                diveLayer()
                            },
                        ) {
                            HomePager(
                                pageCount = pagerPages,
                                position = pagePosition,
                                enabled = !stress && !folderVisible && !searchVisible && !menuVisible && !sheetVisible,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = pageTop, bottom = pageBottom)
                                    // Pulling the home screen down opens search under the finger.
                                    .draggable(
                                        state = rememberDraggableState { delta ->
                                            val pulled = search.value + delta / pullPx
                                            search.snapTo(pulled.coerceIn(0f, 1.1f))
                                        },
                                        orientation = Orientation.Vertical,
                                        enabled = !stress && !folderVisible && !session.editing,
                                        onDragStopped = { velocity ->
                                            val perSecond = velocity / pullPx
                                            val opens = search.value + perSecond * 0.15f > 0.5f
                                            if (opens) haptics.tick()
                                            search.animateTo(if (opens) 1f else 0f, initialVelocity = perSecond)
                                        },
                                    )
                                    // A tap on empty space ends editing. Icons do not react to
                                    // taps while they are being arranged, so a tap on one falls
                                    // through to here and must be told apart.
                                    .pointerInput(grid) {
                                        detectTapGestures { at ->
                                            val onIcon = grid.iconAt(Offset(at.x, at.y + grid.top), slack) != null
                                            if (!onIcon) stopEditing()
                                        }
                                    },
                            ) { index ->
                                if (index == libraryPage) {
                                    LibraryPage(
                                        sections = library,
                                        sidePadding = PageSidePadding,
                                        lightText = glass.prefersLightTextAt(0f, 1f),
                                        onLaunch = { app, bounds -> launchFrom(app, bounds, LaunchOrigin.Library) },
                                        onMenu = { app, bounds ->
                                            menuTarget = MenuTarget(app, bounds)
                                            menu.animateTo(1f)
                                        },
                                        onOpen = { section, bounds ->
                                            openShelf = section.id
                                            shelfOrigin = bounds
                                            haptics.tap()
                                            sheet.animateTo(1f)
                                        },
                                    )
                                    return@HomePager
                                }
                                val widgets = shown.widgetsOn(index)
                                val pageGrid = remember(screen, widgets) {
                                    screen.grid.below(WidgetBand.rows(widgets, rows))
                                }
                                HomePage(
                                    items = pages.getOrElse(index) { emptyList() },
                                    grid = pageGrid,
                                    editing = session.editing,
                                    visuals = visuals,
                                    wave = wave,
                                    showLabels = showLabels,
                                    hiddenFolder = { if (folderVisible) openFolderKey else null },
                                    onLaunch = launch,
                                    onFolderClick = openFolderAt,
                                    onUninstall = { viewModel.repository.requestUninstall(it, view) },
                                )
                                if (widgets.isNotEmpty()) {
                                    val pageWidth = screen.grid.width
                                    WidgetBandView(
                                        widgets = widgets,
                                        geometry = remember(screen, widgets) {
                                            BandGeometry.of(screen.grid, widgets, with(density) { WidgetGap.toPx() })
                                        },
                                        rowHeight = with(density) { pageGrid.cellHeight.toDp() },
                                        airborne = widgetDrag?.id,
                                        // The finger is on the screen; the band is on its page.
                                        carried = {
                                            Offset(
                                                dragX.value - (index - pagePosition.value) * pageWidth,
                                                dragY.value - screen.grid.top,
                                            )
                                        },
                                        editing = session.editing,
                                        edit = { edit.value },
                                        onRemove = {
                                            haptics.tick()
                                            viewModel.removeWidget(it.id)
                                        },
                                        onResize = { widget, size -> viewModel.resizeWidget(widget.id, size) },
                                        onStack = { front ->
                                            haptics.tap()
                                            stackOnto = front.id
                                            picker.animateTo(1f)
                                        },
                                        onTap = { widget ->
                                            if (widget.kind == WidgetKind.Calendar) {
                                                haptics.tap()
                                                // First the user's leave; once given, their calendar.
                                                if (agenda.allowed) onOpenCalendar() else onRequestCalendar()
                                            }
                                            if (widget.kind == WidgetKind.Weather) {
                                                haptics.tap()
                                                // Without a town there is nothing to ask for yet.
                                                if (settings.weatherPlace == null) {
                                                    places.animateTo(1f)
                                                } else {
                                                    viewModel.refreshWeather(force = true)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            diveLayer()
                            // The setup's card stands where the dock is: the dock makes way.
                            alpha = (1f - prompt.value).coerceIn(0f, 1f)
                        },
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = DockBottomGap),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // In edit mode the search pill hands its place to the edit controls.
                            Box(Modifier.fillMaxWidth().height(EditBarHeight), contentAlignment = Alignment.Center) {
                                SearchPill(
                                    pageCount = pagerPages,
                                    position = pagePosition,
                                    hide = { max(recede(), edit.value) },
                                    enabled = !session.editing,
                                    onClick = { search.animateTo(1f) },
                                )
                                if (editVisible) {
                                    EditBar(
                                        shown = { edit.value * (1f - recede()) },
                                        canUndo = historyState.canUndo,
                                        canRedo = historyState.canRedo,
                                        onSettings = openPanel,
                                        onAddWidget = {
                                            stackOnto = null
                                            picker.animateTo(1f)
                                        },
                                        onUndo = {
                                            haptics.tick()
                                            viewModel.undo()
                                        },
                                        onRedo = {
                                            haptics.tick()
                                            viewModel.redo()
                                        },
                                        onDone = stopEditing,
                                    )
                                }
                            }
                            Spacer(Modifier.height(IndicatorGap - (EditBarHeight - IndicatorHeight) / 2))
                            Dock(
                                items = shown.dock,
                                geometry = geometry.dock,
                                editing = session.editing,
                                visuals = visuals,
                                wave = wave,
                                recede = recede,
                                hiddenFolder = { if (folderVisible) openFolderKey else null },
                                onLaunch = launch,
                                onFolderClick = openFolderAt,
                                onUninstall = { viewModel.repository.requestUninstall(it, view) },
                            )
                        }
                    }

                    val shownFolder = liveFolder ?: lastFolder
                    if (folderVisible && shownFolder != null) {
                        FolderOverlay(
                            progress = folder,
                            tileBounds = folderTile,
                            folder = shownFolder,
                            launchEnabled = !session.editing,
                            order = folderDrag?.takeIf { it.folderId == shownFolder.id }?.order,
                            airborne = { folderDrag?.app?.key },
                            onRename = { viewModel.renameFolder(shownFolder.id, it) },
                            onDismiss = closeFolder,
                            // Caught on its way down, the folder opens again from where it is.
                            onReopen = { folder.animateTo(1f, LucentSprings.bouncy()) },
                            onLaunch = { app, bounds -> launchFrom(app, bounds, LaunchOrigin.Folder) },
                        )
                    }

                    val shelf = library.firstOrNull { it.id == openShelf }
                    if (sheetVisible && shelf != null) {
                        LibrarySheet(
                            progress = sheet,
                            section = shelf,
                            origin = shelfOrigin,
                            onLaunch = { app, bounds -> launchFrom(app, bounds, LaunchOrigin.Library) },
                            onMenu = { app, bounds ->
                                menuTarget = MenuTarget(app, bounds)
                                menu.animateTo(1f)
                            },
                            onDismiss = closeSheet,
                        )
                    }

                    val airborne = session.dragged ?: folderDrag?.let { HomeItem.App(it.app) }
                    if (airborne != null) DragOverlay(airborne, dragX, dragY, lift, sink)

                    val menuFor = menuTarget
                    if (menuVisible && menuFor != null) {
                        ItemMenu(
                            progress = menu,
                            target = menuFor,
                            onHome = layout.holds(menuFor.app.key),
                            onShortcut = { shortcut ->
                                closeMenu()
                                val bounds = menuFor.bounds
                                if (viewModel.repository.launchShortcut(shortcut, view, bounds.toAndroidRect())) {
                                    playOpening(menuFor.app, bounds, LaunchOrigin.Page)
                                }
                            },
                            onToggleHome = {
                                closeMenu()
                                haptics.confirm()
                                if (layout.holds(menuFor.app.key)) {
                                    viewModel.removeFromHome(menuFor.app)
                                } else {
                                    viewModel.addToHome(menuFor.app)
                                }
                            },
                            onEditHome = {
                                closeMenu()
                                closeSheet()
                                closeFolder()
                                startEditing()
                            },
                            onAppInfo = {
                                closeMenu()
                                viewModel.repository.showAppInfo(menuFor.app, view, menuFor.bounds.toAndroidRect())
                            },
                            onUninstall = {
                                closeMenu()
                                viewModel.repository.requestUninstall(menuFor.app, view)
                            },
                            onDismiss = closeMenu,
                        )
                    }
                }

                if (settings.showFrameMeter) {
                    FrameMeter(
                        report = report.copy(quality = quality),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(start = 14.dp, top = 12.dp),
                    )
                }

                if (searchVisible) {
                    SearchOverlay(
                        progress = search,
                        active = search.target >= 1f,
                        suggestions = suggestions,
                        search = viewModel::search,
                        onLaunch = { app, bounds ->
                            launch(app, bounds)
                            closeSearch()
                        },
                        onDismiss = closeSearch,
                    )
                }

                if (panelVisible) {
                    ControlPanel(
                        progress = panel,
                        settings = settings,
                        activeQuality = quality,
                        stress = stress,
                        isDefaultHome = defaultHome,
                        badgeAccess = deviceStatus.badgeAccess,
                        onOpenBadgeAccess = onOpenBadgeAccess,
                        tiltAvailable = tiltSensor.available,
                        iconPacks = iconPacks,
                        onChooseWeatherPlace = {
                            closePanel()
                            places.animateTo(1f)
                        },
                        onChooseConcealedApps = {
                            closePanel()
                            concealer.animateTo(1f)
                        },
                        onTakeOver = {
                            closePanel()
                            viewModel.readOtherLauncher()
                            takeover.animateTo(1f)
                        },
                        onRunSetup = {
                            closePanel()
                            stopEditing()
                            viewModel.update { it.copy(onboardingDone = false) }
                        },
                        onSettings = viewModel::update,
                        onStress = { stress = it },
                        onPickPhoto = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onRequestDefaultHome = onRequestDefaultHome,
                        onDismiss = closePanel,
                    )
                }

                if (placesVisible) {
                    WeatherPlaceSheet(
                        progress = places,
                        active = places.target >= 1f,
                        current = settings.weatherPlace,
                        position = positionStatus,
                        search = viewModel::searchPlaces,
                        onUsePosition = {
                            haptics.tap()
                            awaitingPosition = true
                            // The system asks the first time; after that it is just done.
                            if (viewModel.positionAllowed()) viewModel.followPosition() else onRequestPosition()
                        },
                        onPick = { place ->
                            haptics.confirm()
                            viewModel.setWeatherPlace(place)
                            closePlaces()
                        },
                        onDismiss = closePlaces,
                    )
                }

                if (concealerVisible) {
                    val everyApp by viewModel.allApps.collectAsStateWithLifecycle()
                    ConcealedAppsSheet(
                        progress = concealer,
                        apps = everyApp,
                        concealed = settings.concealedApps,
                        onToggle = { app, concealed ->
                            // What was being arranged may hold the app; that ends first.
                            stopEditing()
                            viewModel.setConcealed(app.key, concealed)
                        },
                        onDismiss = closeConcealer,
                    )
                }

                if (takeoverVisible) {
                    val state by viewModel.takeover.collectAsStateWithLifecycle()
                    TakeoverSheet(
                        progress = takeover,
                        state = state,
                        columns = settings.grid.columns,
                        onApply = {
                            if (viewModel.applyTakeover()) haptics.confirm()
                            takeover.animateTo(0f, LucentSprings.snappy())
                        },
                        onDismiss = closeTakeover,
                    )
                }

                if (pickerVisible) {
                    val onto = stackOnto
                    WidgetPicker(
                        progress = picker,
                        kinds = HouseWidgets,
                        providers = widgetProviders,
                        // A probe of the smallest size: if that does not fit, nothing does.
                        // A stack takes no more room than the widget it grows from.
                        hasRoom = onto != null || WidgetBand.fits(
                            shown.widgetsOn(page) + HomeWidget("?", WidgetKind.Clock, WidgetSize.Small),
                            rows,
                        ),
                        stacking = onto != null,
                        onPick = { kind ->
                            val added = if (onto != null) {
                                viewModel.stackWidget(onto, kind)
                            } else {
                                viewModel.addWidget(page, kind, WidgetSize.Small)
                            }
                            if (added) haptics.confirm()
                            closePicker()
                        },
                        onPickProvider = { provider ->
                            if (onto != null) {
                                // It takes the size of the place it is stacked in.
                                onAddAppWidget(provider, page, WidgetSize.Small, onto)
                                closePicker()
                                return@WidgetPicker
                            }
                            val wanted = WidgetSize.fitting(
                                provider.minWidthDp,
                                provider.minHeightDp,
                                pageWidthDp = maxWidth.value,
                                rowHeightDp = with(density) { grid.cellHeight.toDp() }.value,
                            )
                            // The system may still have a question for the user, and the widget
                            // a screen of its own: the activity sees it through.
                            WidgetBand.sizeFor(shown.widgetsOn(page), wanted, rows)?.let { size ->
                                onAddAppWidget(provider, page, size, null)
                            }
                            closePicker()
                        },
                        onDismiss = closePicker,
                    )
                }

                if (promptVisible) {
                    Onboarding(
                        progress = prompt,
                        step = setupStep,
                        settings = settings,
                        device = deviceStatus,
                        onSettings = viewModel::update,
                        onRequestDefaultHome = onRequestDefaultHome,
                        onOpenBattery = onOpenBattery,
                        onOpenStartup = onOpenStartup,
                        onStep = { setupStep = it },
                        onDone = finishSetup,
                    )
                }

                val launching = cardLaunch
                if (cardVisible && launching != null) LaunchCard(progress = card, launch = launching)
            }
        }
    }
}

/**
 * A widget carried to another place.
 *
 * @param id the widget in front of the place carried.
 * @param original the arrangement it was picked up in.
 * @param preview the arrangement shown while it is carried: the others make room for it.
 * @param held false once the finger is up and the pane is only flying to its place.
 */
private data class WidgetDrag(val id: String, val original: HomeLayout, val preview: HomeLayout, val held: Boolean)

/**
 * An app carried about inside the open folder.
 *
 * @param order the folder's apps as shown while it is carried: the others make room for it.
 * @param held false once the finger is up and the icon is only flying to its place.
 */
private data class FolderDrag(val folderId: String, val app: AppEntry, val order: List<AppEntry>, val held: Boolean)

private fun Rect.toAndroidRect() =
    android.graphics.Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

/**
 * The icon in the air. It is drawn above everything, apart from its cell, so it can cross
 * from a page to the dock or out of a folder without ever being re-created.
 *
 * @param sink 0 while carried, 1 once swallowed by the folder it was dropped on.
 */
@Composable
private fun DragOverlay(item: HomeItem, x: SpringValue, y: SpringValue, lift: SpringValue, sink: SpringValue) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.size(LocalIconSize.current).graphicsLayer {
                val sunk = sink.value.coerceIn(0f, 1f)
                val scale = lerp(1f, LIFT_SCALE, lift.value) * lerp(1f, 0.35f, sunk)
                translationX = x.value - size.width / 2f
                translationY = y.value - size.height / 2f
                scaleX = scale
                scaleY = scale
                alpha = lerp(1f, 0.92f, lift.value.coerceIn(0f, 1f)) * (1f - sunk)
            },
        ) {
            when (item) {
                is HomeItem.App -> AppIcon(item.entry, LocalIconSize.current)
                is HomeItem.Folder -> FolderTile(item.apps, hidden = { false }, enabled = false, onClick = {})
            }
        }
    }
}

/** A soft plate swelling behind the icon that would take the dragged app in. */
@Composable
private fun MergeHalo(progress: SpringValue, center: () -> Offset) {
    val iconSize = LocalIconSize.current
    val shape = remember(iconSize) { IconShape.shape(iconSize * HALO_SCALE) }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val p = progress.value.coerceIn(0f, 1.2f)
            if (p < 0.01f) return@drawBehind
            val side = iconSize.toPx() * lerp(1f, HALO_SCALE, p)
            val at = center()
            val outline = shape.createOutline(Size(side, side), layoutDirection, this)
            translate(at.x - side / 2f, at.y - side / 2f) {
                drawOutline(outline, Color.White.copy(alpha = (0.34f * p).coerceIn(0f, 1f)))
            }
        },
    )
}

/** The widgets Lucent can add today. */
private val HouseWidgets = listOf(WidgetKind.Clock, WidgetKind.Calendar, WidgetKind.Weather, WidgetKind.Battery)

/** How often a home screen left in front looks at the age of its weather. */
private const val WEATHER_CHECK_MILLIS = 5 * 60 * 1000L
