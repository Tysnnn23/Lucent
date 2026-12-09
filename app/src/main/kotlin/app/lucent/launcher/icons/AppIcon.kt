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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppSource
import kotlin.math.roundToInt

val LocalAppRepository = staticCompositionLocalOf<AppSource> {
    error("No AppSource provided")
}

/**
 * An app icon in Lucent's silhouette, with a thin specular rim that makes it read as a slab of
 * glass lit from the top-left. The bitmap arrives asynchronously; until then a neutral
 * placeholder of the same shape holds the place so layouts never jump.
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
                val clip = (outline as? Outline.Generic)?.path ?: Path().apply {
                    when (outline) {
                        is Outline.Rounded -> addRoundRect(outline.roundRect)
                        is Outline.Rectangle -> addRect(outline.rect)
                        is Outline.Generic -> Unit
                    }
                }
                val rim = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.5f),
                    0.42f to Color.White.copy(alpha = 0.04f),
                    0.7f to Color.White.copy(alpha = 0.02f),
                    1f to Color.White.copy(alpha = 0.22f),
                    start = Offset.Zero,
                    end = Offset(this.size.width, this.size.height),
                )
                // Stroke is centred on the outline; clipping keeps only the inner half.
                val stroke = Stroke(width = 2.2.dp.toPx())
                val pixels = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt())
                onDrawBehind {
                    val image = bitmap
                    if (image != null) {
                        drawImage(image = image, dstSize = pixels, filterQuality = FilterQuality.Medium)
                    } else {
                        drawOutline(outline, Color.White.copy(alpha = 0.14f))
                    }
                    clipPath(clip) {
                        drawOutline(outline = outline, brush = rim, style = stroke, blendMode = BlendMode.Plus)
                    }
                }
            },
    )
}
