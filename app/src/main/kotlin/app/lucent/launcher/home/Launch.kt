package app.lucent.launcher.home

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import app.lucent.launcher.icons.IconShape
import app.lucent.launcher.icons.RenderedIcon
import app.lucent.launcher.motion.SpringValue
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt

/**
 * What an opening app grows out of, and folds back into on the way home: where its icon is
 * and what it looks like.
 *
 * @property key the app, so that its icon can be found again when the screen comes back.
 * @property from where the icon was; outside the pages, [bounds] only stays true for as long
 *   as that place is still on screen.
 */
internal class CardLaunch(val bounds: Rect?, val icon: RenderedIcon?, val key: String, val from: LaunchOrigin)

/** Where on the home screen an app was opened from. */
internal enum class LaunchOrigin {
    /** A page, the dock, search or a menu: the app's icon is looked up again on the way back. */
    Page,

    /** Inside an open folder. */
    Folder,

    /** The app library, or a shelf opened from it. */
    Library,
}

private val NeutralCard = Color(0xFF1C1C1E)

/** How much the icon's picture grows, relative to the icon, while it dissolves into the card. */
private const val ICON_GROWTH = 2.2f

/**
 * The opening of an app, played by the home screen itself.
 *
 * A card in the icon's own colour grows from the icon's bounds to the whole screen on a
 * spring, its corners easing from the icon's to the display's, while the icon's picture
 * swells and dissolves into it. The app's window fades in on top. Because the card is drawn
 * here rather than by the system, it runs at the display's refresh rate with Lucent's physics,
 * and shrinks back into the icon if the launch is abandoned.
 */
@Composable
internal fun LaunchCard(progress: SpringValue, launch: CardLaunch) {
    val view = LocalView.current
    val displayRadius = remember(view) { displayCornerRadius(view) }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val p = progress.value.coerceIn(0f, 1f)
            val from = launch.bounds ?: Rect(center = center, radius = IconSize.toPx() / 2f)
            val iconSide = from.width
            val left = lerp(from.left, 0f, p)
            val top = lerp(from.top, 0f, p)
            val width = lerp(from.right, size.width, p) - left
            val height = lerp(from.bottom, size.height, p) - top
            val radius = lerp(iconSide * IconShape.CORNER_RATIO, displayRadius, p)

            val outline = RoundedRectangle(radius.toDp()).createOutline(Size(width, height), layoutDirection, this)
            translate(left, top) { drawOutline(outline, launch.icon?.color ?: NeutralCard) }

            val image = launch.icon?.image ?: return@drawBehind
            val visible = 1f - ((p - 0.06f) / 0.5f).coerceIn(0f, 1f)
            if (visible <= 0f) return@drawBehind
            val side = from.width * lerp(1f, ICON_GROWTH, p)
            drawImage(
                image = image,
                dstOffset = IntOffset(
                    (left + (width - side) / 2f).roundToInt(),
                    (top + (height - side) / 2f).roundToInt(),
                ),
                dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                alpha = visible,
                filterQuality = FilterQuality.Medium,
            )
        },
    )
}

/** Radius of the display's own rounded corners, in pixels; zero when unknown or square. */
private fun displayCornerRadius(view: View): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0f
    return view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
}
