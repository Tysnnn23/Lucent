package app.lucent.launcher.wallpaper

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.lucent.launcher.glass.BoxBlur
import app.lucent.launcher.glass.LocalGlass
import app.lucent.launcher.glass.Luminance
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Draws the wallpaper and keeps the glass system's static blur in sync with it.
 *
 * The wallpaper is recorded into its own offscreen layer: while it is not animating the GPU
 * reuses that texture, so glass surfaces that sample it (several per frame) never re-run the
 * wallpaper shader.
 *
 * @param image decoded user image, required when [wallpaper] is [Wallpaper.Image].
 * @param time seconds fed to procedural wallpapers; read at draw time, so advancing it
 *   animates the wallpaper without recomposition. Keep it constant for a still wallpaper.
 * @param bleed how much wider than the screen the picture is, on each side, so that it can
 *   drift without showing an edge. The extra is drawn, not stretched: the picture keeps the
 *   sharpness it has standing still.
 * @param drift moves the finished picture (parallax). It is applied to the recorded texture,
 *   so drifting never draws the wallpaper again, and glass that looks through it sees it
 *   where it really is.
 */
@Composable
fun WallpaperLayer(
    wallpaper: Wallpaper,
    image: ImageBitmap?,
    time: () -> Float,
    modifier: Modifier = Modifier,
    bleed: Dp = 0.dp,
    drift: GraphicsLayerScope.() -> Unit = {},
) {
    val glass = LocalGlass.current
    val layer = rememberGraphicsLayer()
    val painter = remember(wallpaper, image) { WallpaperPainter(wallpaper, image) }

    // Size of the last recorded frame; zero until the wallpaper has actually been drawn.
    val recorded = remember(painter) { MutableStateFlow(IntSize.Zero) }

    Box(
        modifier
            .graphicsLayer { drift() }
            .layout { measurable, constraints ->
                val extra = bleed.roundToPx()
                val width = constraints.maxWidth + 2 * extra
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-extra, 0) }
            }
            .drawBehind {
                layer.compositingStrategy = CompositingStrategy.Offscreen
                layer.record { with(painter) { paint(time()) } }
                drawLayer(layer)
                recorded.value = IntSize(size.width.roundToInt(), size.height.roundToInt())
            },
    )

    // Rebuild the static blur whenever the picture changes. Time is deliberately not a key:
    // the static tier shows a frozen, blurred frame even if the wallpaper animates.
    LaunchedEffect(painter, bleed) {
        // A snapshot taken before the first draw would be empty, so wait for a real frame,
        // then one more for the recording to reach the render thread.
        recorded.first { it.width > 0 && it.height > 0 }
        withFrameNanos { }
        val blurred = runCatching {
            val snapshot = layer.toImageBitmap()
            // Glass lines the blurred picture up with the screen, so the bleed is left out.
            val visibleWidth = glass.rootSize.width.takeIf { it in 1..snapshot.width } ?: snapshot.width
            withContext(Dispatchers.Default) { StaticBlur.from(snapshot.asAndroidBitmap(), visibleWidth) }
        }.getOrNull()
        // Without a snapshot the previous wallpaper's blur must not linger: surfaces fall
        // back to the cheapest live tier instead (see GlassEnvironment.spec).
        glass.staticImage = blurred?.image
        if (blurred != null) glass.wallpaperLuminance = blurred.luminance
        glass.wallpaperRows = blurred?.rows
    }
}

private class WallpaperPainter(private val wallpaper: Wallpaper, private val image: ImageBitmap?) {
    private val shader: RuntimeShader? = (wallpaper as? Wallpaper.Procedural)?.let { RuntimeShader(it.shader.source) }
    private val brush = shader?.let { ShaderBrush(it) }

    fun DrawScope.paint(timeSeconds: Float) {
        val shader = shader
        val brush = brush
        when {
            shader != null && brush != null -> {
                shader.setFloatUniform("iResolution", size.width, size.height)
                shader.setFloatUniform("iTime", timeSeconds)
                drawRect(brush)
            }

            image != null -> drawCenterCropped(image)

            else -> drawRect(Color.Black)
        }
    }

    private fun DrawScope.drawCenterCropped(image: ImageBitmap) {
        val scale = max(size.width / image.width, size.height / image.height)
        val srcWidth = (size.width / scale).roundToInt().coerceIn(1, image.width)
        val srcHeight = (size.height / scale).roundToInt().coerceIn(1, image.height)
        drawImage(
            image = image,
            srcOffset = IntOffset((image.width - srcWidth) / 2, (image.height - srcHeight) / 2),
            srcSize = IntSize(srcWidth, srcHeight),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.High,
        )
    }
}

/** Builds the tiny blurred wallpaper used by the static glass tier. */
internal object StaticBlur {
    private const val TARGET_WIDTH = 96
    private const val RADIUS = 3

    class Result(val image: ImageBitmap, val luminance: Float, val rows: FloatArray)

    /** @param visibleWidth width of the middle part of [snapshot] to keep; all of it by default. */
    fun from(snapshot: Bitmap, visibleWidth: Int = snapshot.width): Result {
        // Layer snapshots are hardware bitmaps; pixels can only be read from a software copy.
        val readable = if (snapshot.config == Bitmap.Config.HARDWARE) {
            snapshot.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            snapshot
        }
        val software = if (visibleWidth in 1 until readable.width) {
            val cropped = Bitmap.createBitmap(
                readable,
                (readable.width - visibleWidth) / 2,
                0,
                visibleWidth,
                readable.height,
            )
            if (readable !== snapshot && cropped !== readable) readable.recycle()
            cropped
        } else {
            readable
        }
        val width = TARGET_WIDTH
        val height = (TARGET_WIDTH.toFloat() * software.height / software.width).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(software, width, height, true)
        if (software !== snapshot) software.recycle()

        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (small !== software) small.recycle()
        BoxBlur.blur(pixels, width, height, RADIUS)
        val image = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
        return Result(image, Luminance.average(pixels), Luminance.rows(pixels, width, height))
    }
}
