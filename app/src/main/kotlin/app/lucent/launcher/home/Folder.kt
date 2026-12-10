package app.lucent.launcher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** How much the screen is darkened behind an open folder. */
private const val FOLDER_SCRIM = 0.18f

/** The closed folder: a glass tile showing its first nine apps in miniature. */
@Composable
internal fun FolderTile(
    apps: List<AppEntry>,
    hidden: () -> Boolean,
    enabled: Boolean = true,
    onClick: (Rect) -> Unit,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val size = LocalIconSize.current
    val shape = remember(size) { IconShape.shape(size) }
    Box(
        Modifier
            // While the overlay is up it *is* the folder; the tile steps aside.
            .graphicsLayer { alpha = if (hidden()) 0f else 1f }
            .onGloballyPositioned { coordinates[0] = it }
            .pressable(pressedScale = 0.94f, enabled = enabled) {
                coordinates[0]?.takeIf { it.isAttached }?.let { onClick(it.boundsInRoot()) }
            }
            .size(size)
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
    launchEnabled: Boolean = true,
    airborne: () -> String? = { null },
) {
    Layout(
        content = {
            apps.take(FOLDER_CAPACITY).forEachIndexed { index, app ->
                key(app.key) {
                    // Column and row of its place; an app given another place slides to it.
                    val slot = rememberPlacement(
                        Offset((index % FOLDER_COLUMNS).toFloat(), (index / FOLDER_COLUMNS).toFloat()),
                    )
                    Column(
                        modifier = Modifier
                            .layoutId(slot)
                            // The one in the air is drawn above everything, not here as well.
                            .graphicsLayer { alpha = if (airborne() == app.key) 0f else 1f },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (onLaunch != null) {
                            LaunchableIcon(app, onLaunch, enabled = launchEnabled)
                        } else {
                            AppIcon(app, IconSize)
                        }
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
        val slots = measurables.map {
            @Suppress("UNCHECKED_CAST")
            it.layoutId as Animatable<Offset, AnimationVector2D>
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                // Sub-pixel placement through the layer keeps the nine cells moving as one.
                placeable.placeWithLayer(0, 0) {
                    val slot = slots[index].value
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = (left + slot.x * pitchX) * scale
                    translationY = (top + slot.y * pitchY) * scale
                }
            }
        }
    }
}

/** The open folder's panel, centred on a screen of [root] pixels. */
internal fun folderPanelRect(root: IntSize, density: Density): Rect = with(density) {
    val width = FolderPanelWidth.toPx()
    val height = width * FOLDER_OPEN_ASPECT
    Rect(Offset((root.width - width) / 2f, (root.height - height) / 2f), Size(width, height))
}

/**
 * Which app of an open folder holding [count] apps is under [position], with the centre of
 * its icon; null between icons or outside the panel.
 */
internal fun folderAppAt(position: Offset, root: IntSize, count: Int, density: Density): Pair<Int, Offset>? =
    with(density) {
        val panel = folderPanelRect(root, density)
        if (!panel.contains(position)) return null
        val scale = panel.width / FolderDesignWidth.toPx()
        val reach = (IconSize.toPx() / 2f + 8.dp.toPx()) * scale
        for (index in 0 until minOf(count, FOLDER_CAPACITY)) {
            val center = folderSlotCenter(index, root, density)
            if (abs(position.x - center.x) <= reach && abs(position.y - center.y) <= reach) return index to center
        }
        null
    }

/** Centre of the icon in place [index] of the open folder. */
internal fun folderSlotCenter(index: Int, root: IntSize, density: Density): Offset = with(density) {
    val panel = folderPanelRect(root, density)
    val scale = panel.width / FolderDesignWidth.toPx()
    val pitchX = (IconSize + FolderGap).toPx()
    val x = (FolderPadding - FolderGap / 2).toPx() + (index % FOLDER_COLUMNS) * pitchX + pitchX / 2f
    val y = FolderOpenTop.toPx() + (index / FOLDER_COLUMNS) * FolderOpenPitch.toPx() + IconSize.toPx() / 2f
    panel.topLeft + Offset(x, y) * scale
}

/** The place of an open folder of [count] apps nearest to [position]. */
internal fun folderSlotNear(position: Offset, root: IntSize, count: Int, density: Density): Int =
    (0 until minOf(count, FOLDER_CAPACITY)).minByOrNull { index ->
        (folderSlotCenter(index, root, density) - position).getDistanceSquared()
    } ?: 0

/**
 * The open folder. Its bounds are interpolated from the tile's bounds to a centred panel by a
 * single spring, so it opens from where the folder sits and can be reversed at any moment.
 * Its name, above the panel, is a text field: tapping it renames the folder.
 *
 * @param launchEnabled false in edit mode, where a tap on an app must not open it.
 * @param order the apps as shown while one of them is carried about inside the folder; null
 *   for the order the folder has.
 * @param airborne key of the app being carried, which is drawn above the folder, not in it.
 */
@Composable
internal fun FolderOverlay(
    progress: SpringValue,
    tileBounds: Rect,
    folder: HomeItem.Folder,
    launchEnabled: Boolean,
    order: List<AppEntry>?,
    airborne: () -> String?,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
    onReopen: () -> Unit,
    onLaunch: (AppEntry, Rect?) -> Unit,
) {
    val glass = LocalGlass.current
    val density = LocalDensity.current
    // The tile it opens from has the size the user gave the icons.
    val tileRadius = with(density) { (tileBounds.width * IconShape.CORNER_RATIO).toDp() }
    // The name is written on the dimmed wallpaper above the panel, in the ink that reads there.
    val lightTitle = remember(glass.wallpaperRows, glass.wallpaperLuminance, glass.rootSize) {
        val screen = glass.rootSize.height.coerceAtLeast(1).toFloat()
        val panelTop = folderPanelRect(glass.rootSize, density).top
        val titleTop = panelTop - with(density) { 60.dp.toPx() }
        glass.prefersLightTextAt(titleTop / screen, panelTop / screen, dimmed = FOLDER_SCRIM)
    }
    val defaultName = stringResource(R.string.folder_default_name)
    val focusManager = LocalFocusManager.current
    var name by remember(folder.id) { mutableStateOf(folder.name ?: defaultName) }
    // The default name is not stored, so that it keeps following the phone's language.
    val commit = { onRename(if (name.trim() == defaultName) "" else name) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures {
                    focusManager.clearFocus()
                    onDismiss()
                }
            }
            .drawBehind { drawRect(Color.Black.copy(alpha = FOLDER_SCRIM * progress.value.coerceIn(0f, 1f))) },
    ) {
        BasicTextField(
            value = name,
            onValueChange = { name = it.replace("\n", "") },
            singleLine = true,
            textStyle = if (lightTitle) LucentType.folderTitle else LucentType.folderTitleDark,
            cursorBrush = SolidColor(if (lightTitle) Color.White else Color(0xFF16161A)),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(Constraints.fixedWidth(FolderPanelWidth.roundToPx()))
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
                }
                // Leaving the field, however it happens, keeps what was typed.
                .onFocusChanged { state -> if (!state.isFocused && name != (folder.name ?: defaultName)) commit() },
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
                // Taps on the panel itself must not fall through to the dismissing scrim; one
                // that catches the folder while it is closing opens it again.
                .pointerInput(Unit) { detectTapGestures { if (progress.target <= 0f) onReopen() } },
        ) {
            FolderContents(
                apps = order ?: folder.apps,
                progress = { progress.value },
                onLaunch = onLaunch,
                modifier = Modifier.fillMaxSize(),
                launchEnabled = launchEnabled,
                airborne = airborne,
            )
        }
    }
}
