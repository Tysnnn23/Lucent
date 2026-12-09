package app.lucent.launcher.icons

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppSource
import kotlin.math.roundToInt

val LocalAppRepository = staticCompositionLocalOf<AppSource> {
    error("No AppSource provided")
}

/**
 * An app icon in Lucent's silhouette. The bitmap (mask and specular rim included, see
 * [IconRenderer]) arrives asynchronously; until then a neutral placeholder of the same shape
 * holds the place so layouts never jump.
 */
@Composable
fun AppIcon(app: AppEntry, size: Dp, modifier: Modifier = Modifier) {
    val repository = LocalAppRepository.current
    val density = LocalDensity.current
    val sizePx = with(density) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, app.key, sizePx) {
        value = repository.icon(app, sizePx, density)
    }
    val shape = remember(size) { IconShape.shape(size) }

    Box(
        modifier
            .size(size)
            .drawWithCache {
                val outline = shape.createOutline(this.size, layoutDirection, this)
                val pixels = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt())
                onDrawBehind {
                    val image = bitmap
                    if (image != null) {
                        drawImage(image = image, dstSize = pixels, filterQuality = FilterQuality.Medium)
                    } else {
                        drawOutline(outline, Color.White.copy(alpha = 0.14f))
                    }
                }
            },
    )
}
