package app.lucent.launcher.lab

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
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
import app.lucent.launcher.icons.IconShape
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
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal val IconSize = 60.dp
private const val GRID_COLUMNS = 4
private val GridRowGap = 18.dp
private val DockHeight = 92.dp
private val DockShape = RoundedRectangle(34.dp)

// The folder is designed once, at this width, and scaled to whatever box it is given. The
// closed tile and the open panel are the same layout at two sizes, which is what lets the
// folder grow out of its own icon without any cross-fade.
private val FolderDesignWidth = 288.dp
private const val FOLDER_OPEN_ASPECT = 320f / 288f
private val FolderPadding = 26.dp
private val FolderGap = 28.dp
private val FolderClosedTop = 26.dp
private val FolderOpenTop = 24.dp
private val FolderClosedPitch = 88.dp
private val FolderOpenPitch = 97.dp
private val FolderPanelWidth = 300.dp
private val FolderPanelRadius = 40.dp
private const val FOLDER_COLUMNS = 3
private const val FOLDER_CAPACITY = 9

/** How far the page behind an open folder is dimmed and defocused (live tiers). */
private const val RECEDED_ALPHA = 0.45f
private val RecededBlur = 14.dp

/** Rubber-band factor: how much of the finger's travel the grid follows when over-dragged. */
private const val GRID_DRAG_RESISTANCE = 0.55f

/**
 * Phase 1: the glass on its own. A dock and one folder over the wallpaper and a page of real
 * icons, with live controls and a frame meter to judge whether it is beautiful and fluid.
 */
@Composable
fun GlassLabScreen(viewModel: LabViewModel, frameMonitor: FrameMonitor, homePresses: Flow<Unit>) {
    // Stored settings load in a few milliseconds; until then the window stays black rather
    // than showing glass with the wrong look.
    val settings = viewModel.settings.collectAsStateWithLifecycle().value ?: return
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val wallpaperImage by viewModel.wallpaperImage.collectAsStateWithLifecycle()
    val report by frameMonitor.report.collectAsStateWithLifecycle()
    val dark = isSystemInDarkTheme()
    // A fixed tier applies at once; in Auto the governor's measured choice is used.
    val quality = settings.glass.qualityMode.fixedQuality() ?: report.quality
    val glass = rememberGlassEnvironment(settings.glass, quality, dark)
    val view = LocalView.current
    val density = LocalDensity.current
    val haptics = rememberHaptics()

    SideEffect {
        glass.settings = settings.glass
        glass.quality = quality
        glass.dark = dark
        frameMonitor.mode = settings.glass.qualityMode
    }

    val folder = rememberSpringValue(0f)
    val panel = rememberSpringValue(0f)
    val gridOffset = rememberSpringValue(0f)
    var folderTile by remember { mutableStateOf(Rect.Zero) }
    val folderVisible by remember { derivedStateOf { folder.value > 0.002f || folder.target > 0f } }
    val panelVisible by remember { derivedStateOf { panel.value > 0.002f || panel.target > 0f } }
    var stress by rememberSaveable { mutableStateOf(false) }
    val wallpaperTime = remember { mutableFloatStateOf(0f) }

    val closeFolder = { folder.animateTo(0f) }
    val closePanel = { panel.animateTo(0f, LucentSprings.snappy()) }
    val launch: (AppEntry, Rect?) -> Unit = { app, bounds ->
        val source = bounds?.let {
            android.graphics.Rect(
                it.left.roundToInt(),
                it.top.roundToInt(),
                it.right.roundToInt(),
                it.bottom.roundToInt(),
            )
        }
        viewModel.repository.launch(app, view, source)
    }

    // A home screen is the bottom of the back stack: Back only ever closes what is open.
    BackHandler(enabled = true) {
        when {
            panel.target > 0f -> closePanel()
            folder.target > 0f -> closeFolder()
        }
    }
    LaunchedEffect(homePresses) {
        homePresses.collect {
            closePanel()
            closeFolder()
        }
    }

    // Stress test: content sweeps behind the glass and the wallpaper animates, so every glass
    // surface has to re-sample and re-blur on every frame.
    LaunchedEffect(stress) {
        if (!stress) {
            gridOffset.animateTo(0f, LucentSprings.soft())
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
            gridOffset.awaitAnimateTo(direction * travel, LucentSprings.of(responseSeconds = 1.6f, dampingRatio = 1f))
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

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.importWallpaper(uri)
    }

    ProvideGlass(glass) {
        CompositionLocalProvider(
            LocalLucentColors provides if (dark) DarkLucentColors else LightLucentColors,
            LocalAppRepository provides viewModel.repository,
        ) {
            Box(Modifier.fillMaxSize().onSizeChanged { glass.rootSize = it }) {
                // Everything in this box is what floating glass (dock, open folder, panel) sees.
                Box(Modifier.fillMaxSize().layerBackdrop(glass.contentBackdrop)) {
                    WallpaperLayer(
                        wallpaper = settings.wallpaper,
                        image = wallpaperImage,
                        time = { wallpaperTime.floatValue },
                        modifier = Modifier.fillMaxSize().layerBackdrop(glass.wallpaperBackdrop),
                    )
                    HomeGrid(
                        items = layout.grid,
                        folderApps = layout.folder,
                        offset = gridOffset,
                        folderProgress = folder,
                        folderHidden = { folderVisible },
                        dragEnabled = !stress && !folderVisible,
                        onLaunch = launch,
                        onFolderClick = { bounds ->
                            folderTile = bounds
                            haptics.tap()
                            folder.animateTo(1f)
                        },
                    )
                }

                Dock(
                    apps = layout.dock,
                    folderProgress = folder,
                    onLaunch = launch,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                if (folderVisible) {
                    FolderOverlay(
                        progress = folder,
                        tileBounds = folderTile,
                        apps = layout.folder,
                        onDismiss = closeFolder,
                        onLaunch = launch,
                    )
                }

                if (settings.showFrameMeter) {
                    FrameMeter(
                        report = report.copy(quality = quality),
                        modifier = Modifier.align(
                            Alignment.TopStart,
                        ).statusBarsPadding().padding(start = 14.dp, top = 12.dp),
                    )
                }

                SettingsButton(
                    onClick = { if (panel.target > 0f) closePanel() else panel.animateTo(1f) },
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 14.dp, top = 6.dp),
                )

                if (panelVisible) {
                    ControlPanel(
                        progress = panel,
                        settings = settings,
                        activeQuality = quality,
                        stress = stress,
                        onSettings = viewModel::update,
                        onStress = { stress = it },
                        onPickPhoto = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onDismiss = closePanel,
                    )
                }
            }
        }
    }
}

private const val STRESS_TIME_SCALE = 8f
private const val METER_REFRESH_MILLIS = 500L

/** An app icon that launches its app, revealing the new window out of the icon's bounds. */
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
private fun IconLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier,
        style = LucentType.iconLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HomeGrid(
    items: List<GridItem>,
    folderApps: List<AppEntry>,
    offset: SpringValue,
    folderProgress: SpringValue,
    folderHidden: () -> Boolean,
    dragEnabled: Boolean,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onFolderClick: (Rect) -> Unit,
) {
    val glass = LocalGlass.current
    Column(
        Modifier
            .fillMaxSize()
            .draggable(
                state = rememberDraggableState { offset.dragBy(it * GRID_DRAG_RESISTANCE) },
                orientation = Orientation.Vertical,
                enabled = dragEnabled,
                onDragStopped = { velocity ->
                    // Hand the finger's velocity to the spring so the release is seamless.
                    offset.animateTo(0f, LucentSprings.soft(), initialVelocity = velocity * GRID_DRAG_RESISTANCE)
                },
            )
            .graphicsLayer {
                // An open folder takes the stage: the page recedes, dims and goes out of
                // focus. The static tier never blurs live content, so there it fades out.
                val p = folderProgress.value.coerceIn(0f, 1f)
                val live = !glass.useStaticBackdrop
                val scale = lerp(1f, 0.94f, p)
                translationY = offset.value
                scaleX = scale
                scaleY = scale
                alpha = lerp(1f, if (live) RECEDED_ALPHA else 0f, p)
                renderEffect = if (live && p > 0.001f) {
                    val radius = RecededBlur.toPx() * p
                    BlurEffect(radius, radius, TileMode.Decal)
                } else {
                    null
                }
            }
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 64.dp),
    ) {
        items.chunked(GRID_COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { item ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        when (item) {
                            is GridItem.App -> key(item.entry.key) {
                                LaunchableIcon(item.entry, onLaunch)
                                Spacer(Modifier.height(6.dp))
                                IconLabel(item.entry.label, Modifier.padding(horizontal = 2.dp))
                            }

                            GridItem.Folder -> {
                                FolderTile(folderApps, hidden = folderHidden, onClick = onFolderClick)
                                Spacer(Modifier.height(6.dp))
                                IconLabel(stringResource(R.string.folder_default_name))
                            }
                        }
                    }
                }
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(GridRowGap))
        }
    }
}

/** The closed folder: a glass tile showing its first nine apps in miniature. */
@Composable
private fun FolderTile(apps: List<AppEntry>, hidden: () -> Boolean, onClick: (Rect) -> Unit) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val shape = remember { IconShape.shape(IconSize) }
    Box(
        Modifier
            // While the overlay is up it *is* the folder; the tile steps aside.
            .graphicsLayer { alpha = if (hidden()) 0f else 1f }
            .onGloballyPositioned { coordinates[0] = it }
            .pressable(pressedScale = 0.94f) {
                coordinates[0]?.takeIf { it.isAttached }?.let { onClick(it.boundsInRoot()) }
            }
            .size(IconSize)
            .glass(shape = { shape }, source = GlassSource.Wallpaper, castShadow = false),
    ) {
        FolderContents(apps = apps, progress = { 0f }, onLaunch = null, modifier = Modifier.fillMaxSize())
    }
}

/**
 * Lays out up to nine apps at [FolderDesignWidth] and scales them to the available width.
 * [progress] (0 closed, 1 open) only spreads the rows to make room for captions.
 */
@Composable
private fun FolderContents(
    apps: List<AppEntry>,
    progress: () -> Float,
    onLaunch: ((AppEntry, Rect?) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            apps.take(FOLDER_CAPACITY).forEach { app ->
                key(app.key) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (onLaunch != null) LaunchableIcon(app, onLaunch) else AppIcon(app, IconSize)
                        Spacer(Modifier.height(6.dp))
                        IconLabel(
                            text = app.label,
                            modifier = Modifier.graphicsLayer { alpha = progress().coerceIn(0f, 1f) },
                        )
                    }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        // Clamp: a spring overshoot may stretch the box, but not rearrange what is inside.
        val p = progress().coerceIn(0f, 1f)
        val scale = constraints.maxWidth / FolderDesignWidth.toPx()
        val cellWidth = (IconSize + FolderGap).roundToPx()
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(cellWidth)) }
        val left = (FolderPadding - FolderGap / 2).toPx()
        val top = lerp(FolderClosedTop, FolderOpenTop, p).toPx()
        val pitchX = (IconSize + FolderGap).toPx()
        val pitchY = lerp(FolderClosedPitch, FolderOpenPitch, p).toPx()
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                val x = left + (index % FOLDER_COLUMNS) * pitchX
                val y = top + (index / FOLDER_COLUMNS) * pitchY
                // Sub-pixel placement through the layer keeps the nine cells moving as one.
                placeable.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = x * scale
                    translationY = y * scale
                }
            }
        }
    }
}

/**
 * The open folder. Its bounds are interpolated from the tile's bounds to a centred panel by a
 * single spring, so it opens from where the folder sits and can be reversed at any moment.
 */
@Composable
private fun FolderOverlay(
    progress: SpringValue,
    tileBounds: Rect,
    apps: List<AppEntry>,
    onDismiss: () -> Unit,
    onLaunch: (AppEntry, Rect?) -> Unit,
) {
    val tileRadius = IconSize * IconShape.CORNER_RATIO
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.18f * progress.value.coerceIn(0f, 1f))) },
    ) {
        BasicText(
            text = stringResource(R.string.folder_default_name),
            style = LucentType.folderTitle,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val panelHeight = FolderPanelWidth.toPx() * FOLDER_OPEN_ASPECT
                    val panelTop = constraints.maxHeight / 2f - panelHeight / 2f
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(
                            x = (constraints.maxWidth - placeable.width) / 2,
                            y = (panelTop - placeable.height - 22.dp.toPx()).roundToInt(),
                        )
                    }
                }
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    alpha = p
                    translationY = lerp(24.dp.toPx(), 0f, p)
                },
        )
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val p = progress.value
                    val clamped = p.coerceIn(0f, 1f)
                    val width = lerp(tileBounds.width, FolderPanelWidth.toPx(), p).coerceAtLeast(1f)
                    val height = width * lerp(1f, FOLDER_OPEN_ASPECT, clamped)
                    val centerX = lerp(tileBounds.center.x, constraints.maxWidth / 2f, p)
                    val centerY = lerp(tileBounds.center.y, constraints.maxHeight / 2f, p)
                    val placeable = measurable.measure(
                        Constraints.fixed(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place((centerX - width / 2f).roundToInt(), (centerY - height / 2f).roundToInt())
                    }
                }
                .glass(
                    shape = { RoundedRectangle(lerp(tileRadius, FolderPanelRadius, progress.value.coerceIn(0f, 1f))) },
                )
                // Taps on the panel itself must not fall through to the dismissing scrim.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            FolderContents(
                apps = apps,
                progress = { progress.value },
                onLaunch = onLaunch,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun Dock(
    apps: List<AppEntry>,
    folderProgress: SpringValue,
    onLaunch: (AppEntry, Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .fillMaxWidth()
            .height(DockHeight)
            .glass(
                shape = { DockShape },
                // The dock bows out while a folder has the stage.
                layerBlock = {
                    val p = folderProgress.value.coerceIn(0f, 1f)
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
