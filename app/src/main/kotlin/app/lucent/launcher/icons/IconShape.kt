package app.lucent.launcher.icons

import android.graphics.Path as AndroidPath
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.shapes.RoundedRectangle

/** The one silhouette shared by every icon, folder tile and widget corner. */
object IconShape {
    /** Corner radius as a fraction of the icon side. */
    const val CORNER_RATIO = 0.232f

    /** Continuous-curvature rounded square for an icon of side [size]. */
    fun shape(size: Dp): RoundedRectangle = RoundedRectangle(cornerRadius = size * CORNER_RATIO)

    /** The same silhouette as a platform path, for masking bitmaps. */
    fun androidPath(sizePx: Int, density: Density): AndroidPath {
        val side = with(density) { sizePx.toDp() }
        val outline = shape(side).createOutline(
            Size(sizePx.toFloat(), sizePx.toFloat()),
            LayoutDirection.Ltr,
            density,
        )
        return when (outline) {
            is Outline.Generic -> AndroidPath(outline.path.asAndroidPath())

            is Outline.Rounded -> AndroidPath().apply {
                val r = outline.roundRect
                addRoundRect(
                    r.left,
                    r.top,
                    r.right,
                    r.bottom,
                    r.topLeftCornerRadius.x,
                    r.topLeftCornerRadius.y,
                    AndroidPath.Direction.CW,
                )
            }

            is Outline.Rectangle -> AndroidPath().apply {
                val r = outline.rect
                addRect(r.left, r.top, r.right, r.bottom, AndroidPath.Direction.CW)
            }
        }
    }
}
