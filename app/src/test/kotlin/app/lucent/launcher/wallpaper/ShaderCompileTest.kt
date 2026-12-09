package app.lucent.launcher.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.media.ImageReader
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * AGSL is compiled at runtime: a typo would only show up as a crash on the device. This runs
 * every wallpaper shader through the real Skia compiler on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ShaderCompileTest {
    @Test
    fun `every procedural wallpaper compiles and accepts its uniforms`() {
        for (wallpaper in ShaderWallpaper.entries) {
            val shader = try {
                RuntimeShader(wallpaper.source)
            } catch (e: IllegalArgumentException) {
                throw AssertionError("${wallpaper.name} does not compile: ${e.message}", e)
            }
            shader.setFloatUniform("iResolution", 1224f, 2700f)
            shader.setFloatUniform("iTime", 12.5f)
        }
    }

    /** Draws each wallpaper small, so that a person (or a later test) can look at them. */
    @Test
    fun `every procedural wallpaper paints something that is not one flat colour`() {
        val folder = File("build/screenshots").apply { mkdirs() }
        for (wallpaper in ShaderWallpaper.entries) {
            val shader = RuntimeShader(wallpaper.source)
            shader.setFloatUniform("iResolution", WIDTH.toFloat(), HEIGHT.toFloat())
            shader.setFloatUniform("iTime", 12.5f)
            val bitmap = render(Paint().apply { this.shader = shader })
            File(folder, "wallpaper-${wallpaper.id}.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            val samples = (0 until 64).map { bitmap.getPixel((it % 8) * WIDTH / 8 + 4, (it / 8) * HEIGHT / 8 + 4) }
            assertTrue("${wallpaper.name} is opaque", samples.all { Color.alpha(it) == 255 })
            assertTrue("${wallpaper.name} has shades", samples.toSet().size > 8)
        }
    }

    /** Runtime shaders only run on the GPU path, so the picture goes through a real renderer. */
    private fun render(paint: Paint): Bitmap {
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 1)
        val node = RenderNode("wallpaper").apply { setPosition(0, 0, WIDTH, HEIGHT) }
        node.beginRecording().drawPaint(paint)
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

    private companion object {
        const val WIDTH = 306
        const val HEIGHT = 675
    }
}
