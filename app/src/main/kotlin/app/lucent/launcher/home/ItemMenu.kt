package app.lucent.launcher.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.lucent.launcher.R
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppShortcut
import app.lucent.launcher.glass.GlassRole
import app.lucent.launcher.glass.glass
import app.lucent.launcher.icons.AppIcon
import app.lucent.launcher.icons.LocalAppRepository
import app.lucent.launcher.motion.SpringValue
import app.lucent.launcher.motion.pressable
import app.lucent.launcher.ui.LocalLucentColors
import app.lucent.launcher.ui.LucentType
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt

/** The app whose menu is open and where its icon is on screen (root coordinates). */
internal class MenuTarget(val app: AppEntry, val bounds: Rect)

private val MenuWidth = 236.dp
private val MenuShape = RoundedRectangle(22.dp)
private val MenuGap = 12.dp
private val MenuMargin = 12.dp
private val RowHeight = 46.dp
private val ShortcutIconSize = 24.dp
private val Destructive = Color(0xFFFF5247)

/**
 * The menu of an app's icon: the actions the app publishes, then Lucent's own. It opens next
 * to the icon, on whichever side has room, and grows out of the corner nearest to it.
 *
 * @param onHome the app has a place on the home screen (and can be taken off it).
 */
@Composable
internal fun ItemMenu(
    progress: SpringValue,
    target: MenuTarget,
    onHome: Boolean,
    onShortcut: (AppShortcut) -> Unit,
    onToggleHome: () -> Unit,
    onEditHome: () -> Unit,
    onAppInfo: () -> Unit,
    onUninstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val repository = LocalAppRepository.current
    val colors = LocalLucentColors.current
    val density = LocalDensity.current
    val shortcuts by produceState(emptyList<AppShortcut>(), target.app.key) { value = repository.shortcuts(target.app) }
    val removable = remember(target.app.key) { repository.canUninstall(target.app) }
    val insets = WindowInsets.systemBars.asPaddingValues()
    val topLimit = with(density) { insets.calculateTopPadding().toPx() }
    val bottomLimit = with(density) { insets.calculateBottomPadding().toPx() }
    // Which corner of the menu touches the icon; decided when the menu is placed.
    val origin = remember { floatArrayOf(0f, 0f) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.2f * progress.value.coerceIn(0f, 1f))) },
    ) {
        // The icon stays sharp above the receded home screen: it is what the menu is about.
        AppIcon(
            app = target.app,
            size = LocalIconSize.current,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(target.bounds.left.roundToInt(), target.bounds.top.roundToInt())
                    }
                }
                .graphicsLayer {
                    val scale = lerp(1f, 1.08f, progress.value)
                    scaleX = scale
                    scaleY = scale
                    alpha = (progress.value * 4f).coerceIn(0f, 1f)
                },
        )
        Column(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val margin = MenuMargin.toPx()
                    val gap = MenuGap.toPx()
                    val bounds = target.bounds
                    val leftHalf = bounds.center.x < constraints.maxWidth / 2f
                    val x = (if (leftHalf) bounds.left else bounds.right - placeable.width)
                        .coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
                    val below = bounds.bottom + gap
                    val fitsBelow = below + placeable.height <= constraints.maxHeight - bottomLimit - margin
                    val y = if (fitsBelow) below else (bounds.top - gap - placeable.height).coerceAtLeast(topLimit)
                    origin[0] = if (leftHalf) 0f else 1f
                    origin[1] = if (fitsBelow) 0f else 1f
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(x.roundToInt(), y.roundToInt())
                    }
                }
                .width(MenuWidth)
                .glass(
                    shape = { MenuShape },
                    role = GlassRole.Thick,
                    layerBlock = {
                        val p = progress.value
                        val scale = lerp(0.3f, 1f, p)
                        transformOrigin = TransformOrigin(origin[0], origin[1])
                        scaleX = scale
                        scaleY = scale
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                    },
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(vertical = 6.dp),
        ) {
            shortcuts.forEach { shortcut ->
                MenuRow(label = shortcut.label, onClick = { onShortcut(shortcut) }) { ShortcutIcon(shortcut) }
            }
            if (shortcuts.isNotEmpty()) {
                Box(
                    Modifier
                        .padding(vertical = 5.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .drawBehind { drawRect(colors.onGlass.copy(alpha = 0.14f)) },
                )
            }
            // Leaving the home screen is not leaving the phone: the app stays in the library.
            MenuRow(
                label = stringResource(if (onHome) R.string.menu_remove_from_home else R.string.menu_add_to_home),
                onClick = onToggleHome,
            )
            MenuRow(label = stringResource(R.string.menu_edit_home), onClick = onEditHome)
            MenuRow(label = stringResource(R.string.menu_app_info), onClick = onAppInfo)
            if (removable) {
                MenuRow(
                    label = stringResource(R.string.menu_uninstall),
                    color = Destructive,
                    onClick = onUninstall,
                )
            }
        }
    }
}

@Composable
private fun MenuRow(
    label: String,
    onClick: () -> Unit,
    color: Color = LocalLucentColors.current.onGlass,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .pressable(pressedScale = 0.97f, onClick = onClick)
            .fillMaxWidth()
            .height(RowHeight)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = LucentType.body.copy(color = color),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** The shortcut's own picture, cut to a disc; nothing when it has none. */
@Composable
private fun ShortcutIcon(shortcut: AppShortcut) {
    val repository = LocalAppRepository.current
    val sizePx = with(LocalDensity.current) { ShortcutIconSize.roundToPx() }
    val image by produceState<ImageBitmap?>(null, shortcut.id, sizePx) {
        value = repository.shortcutIcon(shortcut, sizePx)
    }
    Box(
        Modifier.size(ShortcutIconSize).drawWithContent {
            val picture = image ?: return@drawWithContent
            val disc = Path().apply { addOval(Rect(0f, 0f, size.width, size.height)) }
            clipPath(disc) {
                drawImage(picture, dstSize = IntSize(sizePx, sizePx), filterQuality = FilterQuality.Medium)
            }
        },
    )
}
