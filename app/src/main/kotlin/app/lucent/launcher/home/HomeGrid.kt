package app.lucent.launcher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.LocalAppRepository
import app.lucent.launcher.motion.LucentSprings
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.notifications.Badges
import app.lucent.launcher.ui.Inter
import app.lucent.launcher.ui.LucentType
import kotlin.math.cos
import kotlin.math.sin

/** The size icons are designed at; inside folders, search and menus they always have it. */
internal val IconSize = 60.dp
internal val LabelGap = 6.dp
private val LabelHeight = 16.dp

/** The size of icons on the pages and in the dock, which the user chooses. */
internal val LocalIconSize = compositionLocalOf { IconSize }

/** Height reserved for an icon and its caption, if it has one; they are centred in their cell. */
internal fun cellContentHeight(icon: Dp, labels: Boolean): Dp = if (labels) icon + LabelGap + LabelHeight else icon

/** Height one row of the grid needs: the icon, its caption and the breathing room between rows. */
internal fun rowPitch(icon: Dp, labels: Boolean): Dp = cellContentHeight(icon, labels) + 18.dp

private val BadgeSize = 22.dp
private val BadgeOverhang = 7.dp

// The shiver of icons in edit mode: a few degrees, a few times a second, each icon out of
// step with its neighbours. It is an oscillation, not a transition, so it has no spring.
private const val JIGGLE_DEGREES = 1.7f
private const val JIGGLE_RADIANS_PER_SECOND = 22f
private const val JIGGLE_DRIFT_DP = 0.5f

/**
 * What a cell needs to know about edit mode. Lambdas, read while drawing, so that neither the
 * shiver nor a drag recomposes anything.
 */
@Stable
internal class EditVisuals(
    /** 0 at rest, 1 in edit mode. */
    val strength: () -> Float,
    /** Seconds, running while edit mode is on. */
    val time: () -> Float,
    /** Key of the item in the air, which its cell must not also draw. */
    val airborne: () -> String?,
)

/** Rocks a layer about its centre; [seed] keeps neighbours out of step. */
internal fun GraphicsLayerScope.jiggle(visuals: EditVisuals, seed: Int) {
    val strength = visuals.strength()
    if (strength < 0.001f) return
    val phase = (seed % 7) * 0.9f
    val direction = if (seed % 2 == 0) 1f else -1f
    val angle = visuals.time() * JIGGLE_RADIANS_PER_SECOND + phase
    rotationZ = direction * sin(angle) * JIGGLE_DEGREES * strength
    translationY += cos(angle * 0.5f) * JIGGLE_DRIFT_DP.dp.toPx() * strength
}

/** An offset that moves to each new [target] on a spring, keeping its velocity on the way. */
@Composable
internal fun rememberPlacement(target: Offset): Animatable<Offset, AnimationVector2D> {
    val placement = remember { Animatable(target, Offset.VectorConverter) }
    LaunchedEffect(target) {
        if (placement.targetValue != target) placement.animateTo(target, LucentSprings.default())
    }
    return placement
}

/** An app icon that launches its app, telling where on screen it was tapped. */
@Composable
internal fun LaunchableIcon(
    app: AppEntry,
    onLaunch: (AppEntry, Rect?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = IconSize,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    AppIcon(
        app = app,
        size = size,
        modifier = modifier
            .pressable(enabled = enabled) {
                onLaunch(app, coordinates[0]?.takeIf { it.isAttached }?.boundsInWindow())
            }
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

/** The picture of an item: an app's icon or a folder's tile. */
@Composable
internal fun ItemIcon(
    item: HomeItem,
    editing: Boolean,
    hiddenFolder: () -> String?,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onFolderClick: (HomeItem.Folder, Rect) -> Unit,
) {
    when (item) {
        is HomeItem.App -> LaunchableIcon(item.entry, onLaunch, enabled = !editing, size = LocalIconSize.current)

        is HomeItem.Folder -> FolderTile(
            apps = item.apps,
            hidden = { hiddenFolder() == item.key },
            onClick = { bounds -> onFolderClick(item, bounds) },
        )
    }
}

@Composable
internal fun folderName(folder: HomeItem.Folder): String = folder.name ?: stringResource(R.string.folder_default_name)

/**
 * One page of the grid. Every item sits in a cell of the same size at a place derived from
 * its rank on the page; when the rank changes the item travels there on a spring.
 *
 * @param hiddenFolder key of the folder currently shown by the overlay, if any.
 */
@Composable
internal fun HomePage(
    items: List<HomeItem>,
    grid: GridGeometry,
    editing: Boolean,
    visuals: EditVisuals,
    wave: ReturnWave,
    showLabels: Boolean,
    hiddenFolder: () -> String?,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onFolderClick: (HomeItem.Folder, Rect) -> Unit,
    onUninstall: (AppEntry) -> Unit,
) {
    val density = LocalDensity.current
    val glass = LocalGlass.current
    val cellWidth = with(density) { grid.cellWidth.toDp() }
    val cellHeight = with(density) { grid.cellHeight.toDp() }
    val iconTop = with(density) { grid.iconTop.toDp() }
    val labelOffset = with(density) { (LocalIconSize.current + LabelGap).toPx() }
    val labelHeight = with(density) { LabelHeight.toPx() }
    Box(Modifier.fillMaxSize()) {
        items.forEachIndexed { index, item ->
            key(item.key) {
                val placement = rememberPlacement(grid.cellOrigin(index))
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .requiredSize(cellWidth, cellHeight)
                        .graphicsLayer {
                            val at = placement.value
                            translationX = at.x
                            translationY = at.y
                            alpha = if (visuals.airborne() == item.key) 0f else 1f
                            jiggle(visuals, seed = index)
                            arrive(wave, grid.iconCenter(index))
                        }
                        .padding(top = iconTop),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        ItemIcon(item, editing, hiddenFolder, onLaunch, onFolderClick)
                        if (editing && item is HomeItem.App) UninstallBadge(item.entry, onUninstall)
                        if (!editing) NotificationBadge(item)
                    }
                    if (showLabels) {
                        // A caption is written in the ink that reads on its own stretch of
                        // wallpaper: light on dark, dark on light.
                        val top = grid.top + grid.cellOrigin(index).y + grid.iconTop + labelOffset
                        val screen = glass.rootSize.height.coerceAtLeast(1)
                        val light = glass.prefersLightTextAt(top / screen, (top + labelHeight) / screen)
                        Spacer(Modifier.height(LabelGap))
                        IconLabel(
                            text = when (item) {
                                is HomeItem.App -> item.entry.label
                                is HomeItem.Folder -> folderName(item)
                            },
                            modifier = Modifier.padding(horizontal = 2.dp),
                            style = if (light) LucentType.iconLabel else LucentType.iconLabelDark,
                        )
                    }
                }
            }
        }
    }
}

/** Notifications waiting, by app; empty when the marks are off or Lucent has no access. */
internal val LocalBadges = staticCompositionLocalOf<Map<String, Int>> { NoBadges }
internal val NoBadges: Map<String, Int> = emptyMap()

/**
 * How many notifications [item] is waiting with, on its top right corner: an app's own, or
 * for a folder those of everything in it. Nothing is drawn for none.
 */
@Composable
internal fun BoxScope.NotificationBadge(item: HomeItem) {
    val counts = LocalBadges.current
    if (counts.isEmpty()) return
    val count = item.apps().sumOf { app -> counts[Badges.key(app.packageName, app.user.hashCode())] ?: 0 }
    if (count <= 0) return
    val description = stringResource(R.string.badges_count, count)
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset(x = BadgeOverhang, y = -BadgeOverhang)
            .semantics { contentDescription = description }
            .defaultMinSize(minWidth = BadgeSize, minHeight = BadgeSize)
            .height(BadgeSize)
            .drawBehind { drawRoundRect(NotificationRed, cornerRadius = CornerRadius(size.height / 2f)) }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(Badges.label(count), style = BadgeText, maxLines = 1)
    }
}

private val NotificationRed = Color(0xFFFF3B30)
private val BadgeText = TextStyle(
    fontFamily = Inter,
    fontWeight = FontWeight.SemiBold,
    fontSize = 12.sp,
    lineHeight = 14.sp,
    color = Color.White,
    fontFeatureSettings = "tnum",
)

/**
 * The "remove" mark on an icon in edit mode. Only apps the user can actually uninstall get
 * one: on a system app it would be a button that does nothing.
 */
@Composable
internal fun BoxScope.UninstallBadge(app: AppEntry, onUninstall: (AppEntry) -> Unit) {
    val repository = LocalAppRepository.current
    val removable = remember(app.key) { repository.canUninstall(app) }
    if (!removable) return
    val description = stringResource(R.string.edit_uninstall, app.label)
    Box(
        Modifier
            .align(Alignment.TopStart)
            .offset(x = -BadgeOverhang, y = -BadgeOverhang)
            .semantics { contentDescription = description }
            .pressable(pressedScale = 0.85f) { onUninstall(app) }
            .size(BadgeSize)
            .drawBehind {
                drawCircle(BadgeFill)
                drawCircle(BadgeRim, radius = size.minDimension / 2f - 0.5.dp.toPx(), style = BadgeRimStroke)
                val arm = size.width * 0.24f
                drawLine(
                    color = Color.White,
                    start = Offset(center.x - arm, center.y),
                    end = Offset(center.x + arm, center.y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            },
    )
}

private val BadgeFill = Color(0xE6525258)
private val BadgeRim = Color.White.copy(alpha = 0.28f)
private val BadgeRimStroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f)
