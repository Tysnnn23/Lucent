package app.lucent.launcher.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** How dim the out-of-focus copy is once the content has fully stepped back. */
private const val RECEDED_ALPHA = 0.45f

/** Blur of the out-of-focus copy, as seen on screen. */
private val RecededBlur = 14.dp

/**
 * The out-of-focus copy is drawn this many times smaller than the screen, each way. Blurring
 * costs per pixel, so this makes it sixteen times cheaper, and nothing is lost: what is
 * enlarged again afterwards is a blur.
 */
private const val SOFT_DOWNSCALE = 4f

/**
 * Content that can step back out of focus, as the pages do behind an open folder.
 *
 * Changing a blur's radius makes the GPU blur the whole screen again on every frame of the
 * transition. Here the blur never changes: the content is drawn sharp, and over it a copy
 * blurred once, at a fixed radius and a quarter of the size; going out of focus is a
 * cross-fade between the two. While the content itself does not change, the blurred copy is
 * a texture the GPU keeps, and each frame of the transition costs two quads.
 *
 * @param amount 0 = in focus, 1 = fully stepped back. Read while drawing.
 * @param blur false where live content must never be blurred (the static glass tier): the
 *   content then simply fades out.
 * @param transform applied to the sharp content and its copy alike.
 */
@Composable
internal fun Receding(
    amount: () -> Float,
    blur: () -> Boolean,
    transform: GraphicsLayerScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val sharp = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    // The copy exists only while it shows: at rest the content is drawn exactly once.
    val softShown by remember { derivedStateOf { blur() && amount() > 0.001f } }

    Box(modifier.fillMaxSize().graphicsLayer { transform() }) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = 1f - amount().coerceIn(0f, 1f)
                    // The fade is applied to each icon as it is drawn rather than to a
                    // screen-sized offscreen buffer.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawWithContent {
                    sharp.record { this@drawWithContent.drawContent() }
                    drawLayer(sharp)
                },
        ) {
            content()
        }
        if (softShown) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = amount().coerceIn(0f, 1f) * RECEDED_ALPHA
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    // Nothing that moves is read in here: this block runs once, not per frame,
                    // or the copy would be blurred again every time.
                    .drawBehind {
                        val small = IntSize(
                            ceil(size.width / SOFT_DOWNSCALE).toInt().coerceAtLeast(1),
                            ceil(size.height / SOFT_DOWNSCALE).toInt().coerceAtLeast(1),
                        )
                        val radius = RecededBlur.toPx() / SOFT_DOWNSCALE
                        soft.renderEffect = BlurEffect(radius, radius, TileMode.Decal)
                        soft.record(size = small) {
                            scale(1f / SOFT_DOWNSCALE, pivot = Offset.Zero) { drawLayer(sharp) }
                        }
                        scale(SOFT_DOWNSCALE, pivot = Offset.Zero) { drawLayer(soft) }
                    },
            )
        }
    }
}
