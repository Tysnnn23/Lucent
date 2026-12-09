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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.FrameMonitor
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.ProvideGlass
import app.lucent.launcher.glass.glass
import app.lucent.launcher.glass.rememberGlassEnvironment
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.LocalAppRepository
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.motion.rememberHaptics
import app.lucent.launcher.motion.rememberSpringValue
import app.lucent.launcher.ui.DarkLucentColors
import app.lucent.launcher.ui.LightLucentColors
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import app.lucent.launcher.wallpaper.WallpaperLayer
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal val IconSize = 60.dp

/** Height one row of icons needs: icon, caption and the breathing room between rows. */
private val RowPitch = 100.dp

private val PageTopPadding = 10.dp

/** Extra room above the first row while the frame meter is shown. */
private val FrameMeterRoom = 44.dp
private val PageSidePadding = 14.dp

private val DockHeight = 92.dp
private val DockShape = RoundedRectangle(34.dp)
private val DockBottomGap = 10.dp
private val IndicatorHeight = 24.dp
private val IndicatorShape = RoundedRectangle(12.dp)
private val IndicatorGap = 8.dp
private val DotPitch = 14.dp
private val SearchPillWidth = 104.dp

/** Finger travel that fully opens search when the home screen is pulled down. */
private val SearchPullDistance = 180.dp

/** How long the dots stay after the pages stop, before the pill reads "Search" again. */
private const val DOTS_LINGER_MILLIS = 900L

/** How far the page behind an open folder is dimmed and defocused (live tiers). */
private const val RECEDED_ALPHA = 0.45f
private val RecededBlur = 14.dp

// Opening an app: a card grows out of the icon (see LaunchCard) while the home screen dives
// towards it; coming back, the home screen surfaces again on the same spring.
private const val DIVE_SCALE = 1.18f
private const val DIVE_WALLPAPER_SCALE = 1.06f
private const val ARRIVAL_DIVE = 0.5f
private const val LAUNCH_GRACE_MILLIS = 1200L

private const val STRESS_TIME_SCALE = 8f
private const val METER_REFRESH_MILLIS = 500L

/**
 * The home screen: pages of every installed app over the wallpaper, a glass dock, folders,
 * and the glass controls.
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
    isDefaultHome: StateFlow<Boolean>,
    onRequestDefaultHome: () -> Unit,
) {
    // Stored settings load in a few milliseconds; until then the window stays black rather
    // than showing glass with the wrong look.
    val settings = viewModel.settings.collectAsStateWithLifecycle().value ?: return
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val wallpaperImage by viewModel.wallpaperImage.collectAsStateWithLifecycle()
    val report by frameMonitor.report.collectAsStateWithLifecycle()
    val defaultHome by isDefaultHome.collectAsStateWithLifecycle()
    val dark = isSystemInDarkTheme()
    // A fixed tier applies at once; in Auto the governor's measured choice is used.
    val quality = settings.glass.qualityMode.fixedQuality() ?: report.quality
    val glass = rememberGlassEnvironment(settings.glass, quality, dark)
    val view = LocalView.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val haptics = rememberHaptics()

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
    var cardLaunch by remember { mutableStateOf<CardLaunch?>(null) }
    val stressOffset = rememberSpringValue(0f)
    var divePivot by remember { mutableStateOf(Offset.Unspecified) }
    var launches by remember { mutableIntStateOf(0) }
    var openFolder by remember { mutableStateOf<HomeItem.Folder?>(null) }
    var folderTile by remember { mutableStateOf(Rect.Zero) }
    val folderVisible by remember { derivedStateOf { folder.value > 0.002f || folder.target > 0f } }
    val panelVisible by remember { derivedStateOf { panel.value > 0.002f || panel.target > 0f } }
    val promptVisible by remember { derivedStateOf { prompt.value > 0.002f || prompt.target > 0f } }
    val searchVisible by remember { derivedStateOf { search.value > 0.002f || search.target > 0f } }
    val cardVisible by remember { derivedStateOf { card.value > 0.002f || card.target > 0f } }
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val iconPx = with(density) { IconSize.roundToPx() }
    var stress by rememberSaveable { mutableStateOf(false) }
    val wallpaperTime = remember { mutableFloatStateOf(0f) }

    val closeFolder = { folder.animateTo(0f) }
    val closePanel = { panel.animateTo(0f, LucentSprings.snappy()) }
    val dismissPrompt = { viewModel.update { it.copy(homePromptDismissed = true) } }
    val closeSearch = { search.animateTo(0f) }
    val openPanel = {
        haptics.longPress()
        panel.animateTo(1f)
    }
    val launch: (AppEntry, Rect?) -> Unit = { app, bounds ->
        val source = bounds?.let {
            android.graphics.Rect(
                it.left.roundToInt(),
                it.top.roundToInt(),
                it.right.roundToInt(),
                it.bottom.roundToInt(),
            )
        }
        if (viewModel.launch(app, view, source)) {
            // The opening is played here, by the home screen, on its own spring: a card in
            // the icon's colour grows out of the icon and the app fades in over it.
            cardLaunch = CardLaunch(bounds, viewModel.repository.cachedIcon(app, iconPx))
            divePivot = bounds?.center ?: Offset.Unspecified
            card.snapTo(0f)
            card.animateTo(1f, LucentSprings.launch())
            dive.animateTo(1f, LucentSprings.launch())
            launches++
        }
    }

    // The screen settles into place when it first appears and every time it comes back.
    LaunchedEffect(Unit) { dive.animateTo(0f, LucentSprings.soft()) }
    LaunchedEffect(resumes) {
        resumes.collect {
            card.snapTo(0f)
            dive.animateTo(0f)
        }
    }
    // Once the app covers the screen the card has done its job; it must not be there for a
    // frame when the home screen is shown again.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        card.snapTo(0f)
        search.snapTo(0f)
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

    // Asked once, unprompted; afterwards the same choice lives in the settings panel.
    val askToBeHome = !defaultHome && !settings.homePromptDismissed
    LaunchedEffect(askToBeHome) { prompt.animateTo(if (askToBeHome) 1f else 0f) }

    // A home screen is the bottom of the back stack: Back only ever closes what is open.
    BackHandler(enabled = true) {
        when {
            prompt.target > 0f -> dismissPrompt()
            panel.target > 0f -> closePanel()
            search.target > 0f -> closeSearch()
            folder.target > 0f -> closeFolder()
        }
    }
    LaunchedEffect(homePresses) {
        homePresses.collect {
            when {
                panel.target > 0f || folder.target > 0f || search.target > 0f -> {
                    closePanel()
                    closeFolder()
                    closeSearch()
                }

                // Home on the home screen leads back to the first page.
                else -> pagePosition.animateTo(0f, LucentSprings.page())
            }
        }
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

    // Render every icon in the background as soon as the app list is known, so no page ever
    // has to wait for its icons the first time it is swiped in.
    LaunchedEffect(layout, iconPx) {
        layout.apps.forEach { viewModel.repository.icon(it, iconPx, density) }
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

    // What pushes the pages back: an open folder or search, whichever is further along.
    val recede: () -> Float = { max(folder.value, search.value).coerceIn(0f, 1f) }

    ProvideGlass(glass) {
        CompositionLocalProvider(
            LocalLucentColors provides if (dark) DarkLucentColors else LightLucentColors,
            LocalAppRepository provides viewModel.repository,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { glass.rootSize = it }) {
                val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val pageTop = topInset + PageTopPadding + if (settings.showFrameMeter) FrameMeterRoom else 0.dp
                // Pages stop above the indicator and the dock: nothing scrolls under them, so
                // their glass does not have to be re-blurred while pages move.
                val pageBottom = bottomInset + DockBottomGap + DockHeight + IndicatorGap * 2 + IndicatorHeight
                val rows = rowsThatFit((maxHeight - pageTop - pageBottom).value, RowPitch.value)
                val pages = remember(layout.items, rows) { paginate(layout.items, HOME_COLUMNS, rows) }

                LaunchedEffect(pages.size) {
                    if (pagePosition.target > pages.lastIndex) {
                        pagePosition.animateTo(pages.lastIndex.toFloat(), LucentSprings.page())
                    }
                }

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
                    )
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            // An open folder or search takes the stage: the pages recede, dim
                            // and go out of focus. The static tier never blurs live content, so there
                            // they fade out instead.
                            val p = recede()
                            val live = !glass.useStaticBackdrop
                            val receded = lerp(1f, 0.94f, p)
                            translationY = stressOffset.value
                            scaleX = receded
                            scaleY = receded
                            alpha = lerp(1f, if (live) RECEDED_ALPHA else 0f, p)
                            renderEffect = if (live && p > 0.001f) {
                                val radius = RecededBlur.toPx() * p
                                BlurEffect(radius, radius, TileMode.Decal)
                            } else {
                                null
                            }
                            diveLayer()
                        },
                    ) {
                        HomePager(
                            pageCount = pages.size,
                            position = pagePosition,
                            enabled = !stress && !folderVisible && !searchVisible,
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
                                    enabled = !stress && !folderVisible,
                                    onDragStopped = { velocity ->
                                        val perSecond = velocity / pullPx
                                        val opens = search.value + perSecond * 0.15f > 0.5f
                                        if (opens) haptics.tick()
                                        search.animateTo(if (opens) 1f else 0f, initialVelocity = perSecond)
                                    },
                                )
                                // A long press on empty space opens Lucent's settings.
                                .pointerInput(Unit) { detectTapGestures(onLongPress = { openPanel() }) },
                        ) { index ->
                            HomePage(
                                items = pages.getOrElse(index) { emptyList() },
                                rows = rows,
                                hiddenFolder = { if (folderVisible) openFolder?.key else null },
                                onLaunch = launch,
                                onFolderClick = { item, bounds ->
                                    openFolder = item
                                    folderTile = bounds
                                    haptics.tap()
                                    folder.animateTo(1f)
                                },
                            )
                        }
                    }
                }

                Box(Modifier.fillMaxSize().graphicsLayer { diveLayer() }) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = DockBottomGap),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SearchPill(
                            pageCount = pages.size,
                            position = pagePosition,
                            recede = recede,
                            onClick = { search.animateTo(1f) },
                        )
                        Spacer(Modifier.height(IndicatorGap))
                        Dock(apps = layout.dock, recede = recede, onLaunch = launch)
                    }
                }

                val shownFolder = openFolder
                if (folderVisible && shownFolder != null) {
                    FolderOverlay(
                        progress = folder,
                        tileBounds = folderTile,
                        apps = shownFolder.apps,
                        onDismiss = closeFolder,
                        onLaunch = launch,
                    )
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

                if (promptVisible) {
                    DefaultHomePrompt(progress = prompt, onAccept = onRequestDefaultHome, onLater = dismissPrompt)
                }

                val launching = cardLaunch
                if (cardVisible && launching != null) LaunchCard(progress = card, launch = launching)
            }
        }
    }
}

/** An app icon that launches its app, growing the new window out of the icon's bounds. */
@Composable
internal fun LaunchableIcon(app: AppEntry, onLaunch: (AppEntry, Rect?) -> Unit, modifier: Modifier = Modifier) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    AppIcon(
        app = app,
        size = IconSize,
        modifier = modifier
            .pressable { onLaunch(app, coordinates[0]?.takeIf { it.isAttached }?.boundsInWindow()) }
            .onGloballyPositioned { coordinates[0] = it },
    )
}

@Composable
internal fun IconLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = LucentType.iconLabel) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * One page of the grid. Rows share the height evenly and every page has the same number of
 * rows, so icons sit at the same places on every page.
 *
 * @param hiddenFolder key of the folder currently shown by the overlay, if any.
 */
@Composable
private fun HomePage(
    items: List<HomeItem>,
    rows: Int,
    hiddenFolder: () -> String?,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onFolderClick: (HomeItem.Folder, Rect) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = PageSidePadding)) {
        repeat(rows) { row ->
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                repeat(HOME_COLUMNS) { column ->
                    val item = items.getOrNull(row * HOME_COLUMNS + column)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        when (item) {
                            is HomeItem.App -> key(item.key) {
                                LaunchableIcon(item.entry, onLaunch)
                                Spacer(Modifier.height(6.dp))
                                IconLabel(item.entry.label, Modifier.padding(horizontal = 2.dp))
                            }

                            is HomeItem.Folder -> key(item.key) {
                                FolderTile(
                                    apps = item.apps,
                                    hidden = { hiddenFolder() == item.key },
                                    onClick = { bounds -> onFolderClick(item, bounds) },
                                )
                                Spacer(Modifier.height(6.dp))
                                IconLabel(stringResource(R.string.folder_default_name))
                            }

                            null -> Unit
                        }
                    }
                }
            }
        }
    }
}

/**
 * The pill above the dock. At rest it reads "Search" and opens search; while pages move it
 * shows one dot per page, the current page's being the bright one.
 */
@Composable
private fun SearchPill(pageCount: Int, position: SpringValue, recede: () -> Float, onClick: () -> Unit) {
    val glass = LocalGlass.current
    val dots = rememberSpringValue(0f)
    val moving by remember(position) {
        derivedStateOf { abs(position.value - position.value.roundToInt()) > 0.002f }
    }
    LaunchedEffect(moving, pageCount) {
        if (moving && pageCount > 1) {
            dots.animateTo(1f, LucentSprings.snappy())
        } else {
            delay(DOTS_LINGER_MILLIS)
            dots.animateTo(0f, LucentSprings.snappy())
        }
    }
    // Recomposes when the nearest page changes, not on every frame of a swipe.
    val nearest by remember(position, pageCount) {
        derivedStateOf { position.value.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0)) }
    }
    val label = stringResource(R.string.search)
    val description = label + ", " + stringResource(R.string.page_indicator, nearest + 1, pageCount)
    Box(
        modifier = Modifier
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.94f, onClick = onClick)
            .width(max(SearchPillWidth, DotPitch * (pageCount + 1)))
            .height(IndicatorHeight)
            .glass(
                shape = { IndicatorShape },
                role = GlassRole.Thin,
                // Nothing but wallpaper ever passes behind it.
                source = GlassSource.Wallpaper,
                castShadow = false,
                layerBlock = { alpha = 1f - recede() },
            )
            .drawBehind {
                val ink = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else DotDark
                val shown = dots.value.coerceIn(0f, 1f)
                if (shown > 0.01f) {
                    val pitch = DotPitch.toPx()
                    val first = (size.width - pitch * (pageCount - 1)) / 2f
                    repeat(pageCount) { index ->
                        val closeness = 1f - abs(index - position.value).coerceAtMost(1f)
                        drawCircle(
                            color = ink.copy(alpha = lerp(0.35f, 1f, closeness) * shown),
                            radius = lerp(2.6f, 3.4f, closeness).dp.toPx(),
                            center = Offset(first + pitch * index, size.height / 2f),
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.graphicsLayer { alpha = 1f - dots.value.coerceIn(0f, 1f) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val ink = if (glass.prefersLightContent(GlassRole.Thin)) Color.White else DotDark
            MagnifierGlyph(color = ink, modifier = Modifier.size(11.dp))
            BasicText(text = label, style = LucentType.caption.copy(color = ink, fontWeight = FontWeight.Medium))
        }
    }
}

private val DotDark = Color(0xFF101014)

@Composable
private fun Dock(apps: List<AppEntry>, recede: () -> Float, onLaunch: (AppEntry, Rect?) -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .height(DockHeight)
            .glass(
                shape = { DockShape },
                // The dock bows out while a folder or search has the stage.
                layerBlock = {
                    val p = recede()
                    val scale = lerp(1f, 0.94f, p)
                    alpha = 1f - p
                    scaleX = scale
                    scaleY = scale
                },
            )
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        apps.forEach { app -> key(app.key) { LaunchableIcon(app, onLaunch) } }
    }
}
