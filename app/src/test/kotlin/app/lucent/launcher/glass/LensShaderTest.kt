package app.lucent.launcher.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.media.ImageReader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.lucent.launcher.wallpaper.ShaderWallpaper
import com.kyant.shapes.RoundedRectangle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The lens runs on the graphics chip, written in a language that is only compiled once the
 * app is running. Here it is compiled and run over a scene by the real renderer, so that a
 * mistake shows up as a failed test rather than as a crash, and so that the result can be
 * looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LensShaderTest {
    private val density = 3f

    @Before
    fun speakTheRenderersDialect() {
        LensShader.legacySampling = true
    }

    private class Slab(val x: Float, val y: Float, val width: Float, val height: Float, val radiusDp: Float)

    /** A wallpaper with rows of icons on it: something with edges for the glass to bend. */
    private fun scene(wallpaper: ShaderWallpaper): Bitmap {
        val shader = RuntimeShader(wallpaper.source)
        shader.setFloatUniform("iResolution", WIDTH.toFloat(), HEIGHT.toFloat())
        shader.setFloatUniform("iTime", 12.5f)
        val scene = render { canvas -> canvas.drawPaint(Paint().apply { this.shader = shader }) }
        val canvas = Canvas(scene)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val colors = intArrayOf(0xFFFF8A65.toInt(), 0xFF4FC3F7.toInt(), 0xFFFFF176.toInt(), 0xFF81C784.toInt())
        for (row in 0 until 4) {
            for (column in 0 until 4) {
                paint.color = colors[(row + column) % colors.size]
                val left = 96f + column * 285f
                val top = 60f + row * 250f
                canvas.drawRoundRect(left, top, left + 180f, top + 180f, 44f, 44f, paint)
            }
        }
        return scene
    }

    private fun spec(transparency: Float = 0.3f, role: GlassRole = GlassRole.Regular) =
        glassSpec(GlassSettings(transparency = transparency), GlassQuality.Full, dark = true, role = role)

    /** Lays [slabs] of glass over [scene], as the app does: bent backdrop, tint, then the rim. */
    private fun glaze(scene: Bitmap, slabs: List<Slab>, spec: GlassSpec, name: String): Bitmap {
        val lens = RuntimeShader(LensShader.source)
        val result = render { canvas ->
            canvas.drawBitmap(scene, 0f, 0f, null)
            for (slab in slabs) {
                val radius = (slab.radiusDp * density).coerceAtMost(minOf(slab.width, slab.height) / 2f)
                val bevel = minOf(spec.refractionHeightDp * density, radius)
                val backdrop = BitmapShader(scene, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                backdrop.setLocalMatrix(Matrix().apply { setTranslate(-slab.x, -slab.y) })
                lens.setInputShader(LensShader.CONTENT, backdrop)
                lens.setFloatUniform("size", slab.width, slab.height)
                lens.setFloatUniform("offset", 0f, 0f)
                lens.setFloatUniform("radii", floatArrayOf(radius, radius, radius, radius))
                lens.setFloatUniform("bevel", bevel)
                lens.setFloatUniform(
                    "bend",
                    spec.refractionAmountDp * density * bevel / (spec.refractionHeightDp * density),
                )
                lens.setFloatUniform("spread", spec.dispersion)
                lens.setFloatUniform("light", -0.7071f, -0.7071f)
                lens.setFloatUniform("glow", spec.edgeGlow)
                lens.setFloatUniform("shade", spec.edgeShade)
                canvas.save()
                canvas.translate(slab.x, slab.y)
                canvas.drawRoundRect(0f, 0f, slab.width, slab.height, radius, radius, Paint().apply { shader = lens })
                canvas.restore()
            }
        }
        val image = result.asImageBitmap()
        CanvasDrawScope().draw(
            Density(density),
            LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(image),
            Size(WIDTH.toFloat(), HEIGHT.toFloat()),
        ) {
            for (slab in slabs) {
                translate(slab.x, slab.y) {
                    val shape = RoundedRectangle(slab.radiusDp.dp)
                    val l = spec.tintLuminance
                    val scope = this
                    val size = Size(slab.width, slab.height)
                    CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, scope.drawContext.canvas, size) {
                        val path = outlinePath(shape)
                        drawPath(path, androidx.compose.ui.graphics.Color(l, l, l, spec.tintAlpha))
                        with(Rim()) { draw(shape, spec.highlightAlpha) }
                    }
                }
            }
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return result
    }

    private fun render(draw: (Canvas) -> Unit): Bitmap {
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 1)
        val node = RenderNode("scene").apply { setPosition(0, 0, WIDTH, HEIGHT) }
        draw(node.beginRecording())
        node.endRecording()
        val renderer = HardwareRenderer().apply {
            setSurface(reader.surface)
            setContentRoot(node)
        }
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        reader.acquireNextImage().use { image ->
            val plane = image.planes[0]
            val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, HEIGHT, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            Canvas(bitmap).drawBitmap(padded, 0f, 0f, null)
        }
        renderer.destroy()
        reader.close()
        return bitmap
    }

    private fun luma(color: Int): Int = (Color.red(color) * 3 + Color.green(color) * 6 + Color.blue(color)) / 10

    private val slabs = listOf(
        // A dock, a search pill and a round button.
        Slab(36f, 700f, 1152f, 276f, 34f),
        Slab(450f, 560f, 324f, 96f, 16f),
        Slab(96f, 300f, 150f, 150f, 25f),
    )

    @Test
    fun `the lens leaves the middle of a slab alone and bends what is behind its rim`() {
        val scene = scene(ShaderWallpaper.Prism)
        val clear = spec().copy(tintAlpha = 0f, highlightAlpha = 0f, edgeGlow = 0f, edgeShade = 0f, dispersion = 0f)
        val glazed = glaze(scene, slabs.take(1), clear, "lens-bend-only")
        assertEquals("the middle is seen straight through", scene.getPixel(612, 838), glazed.getPixel(612, 838))
        // The top row of icons under the dock ends at y = 990; its upper edge, at 810, is inside
        // the band on no side, but the icon that straddles the left edge of the dock is.
        val moved = (702 until 760).count { y -> scene.getPixel(180, y) != glazed.getPixel(180, y) }
        assertTrue("the band under the top edge shows something else ($moved)", moved > 10)
    }

    @Test
    fun `the rim is lit at the top left and the bottom right, and faint at the other corners`() {
        val black = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val glazed = glaze(black, slabs.take(1), spec().copy(tintAlpha = 0f), "lens-rim-on-black")
        fun brightest(fromX: Int, toX: Int, y: Int) = (fromX until toX).maxOf { luma(glazed.getPixel(it, y)) }
        val topLeft = brightest(140, 260, 701)
        val topRight = brightest(1000, 1090, 701)
        val bottomRight = brightest(960, 1080, 974)
        val bottomLeft = brightest(140, 230, 974)
        assertTrue("top left $topLeft over top right $topRight", topLeft > topRight * 2)
        assertTrue("bottom right $bottomRight over bottom left $bottomLeft", bottomRight > bottomLeft * 2)
        assertTrue("the middle of the slab stays dark", luma(glazed.getPixel(612, 838)) < 12)
    }

    @Test
    fun `the whole look is drawn over every wallpaper, for a look`() {
        for (wallpaper in listOf(ShaderWallpaper.Prism, ShaderWallpaper.Aurora, ShaderWallpaper.Petal)) {
            val scene = scene(wallpaper)
            val glazed = glaze(scene, slabs, spec(), "lens-${wallpaper.id}")
            assertTrue(glazed.getPixel(612, 838) != 0)
        }
        glaze(scene(ShaderWallpaper.Prism), slabs, spec(transparency = 0f), "lens-prism-clear")
        glaze(scene(ShaderWallpaper.Prism), slabs, spec(transparency = 0.7f), "lens-prism-tinted")
    }

    private companion object {
        const val WIDTH = 1224
        const val HEIGHT = 1040
    }
}
