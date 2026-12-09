package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.GlassSource
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle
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

/** The closed folder: a glass tile showing its first nine apps in miniature. */
@Composable
internal fun FolderTile(apps: List<AppEntry>, hidden: () -> Boolean, onClick: (Rect) -> Unit) {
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
internal fun FolderOverlay(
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
