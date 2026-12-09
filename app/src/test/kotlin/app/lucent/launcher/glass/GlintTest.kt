package app.lucent.launcher.glass

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.shapes.RoundedRectangle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GlintTest {
    private val width = 1140
    private val height = 276

    /** Draws the reflection of a dock-sized slab on black; saved for a look. */
    private fun render(tilt: Offset, name: String): Bitmap {
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(
            Density(3f),
            LayoutDirection.Ltr,
            Canvas(image),
            Size(width.toFloat(), height.toFloat()),
        ) {
            drawRect(Color.Black)
            drawGlint(RoundedRectangle(34.dp), tilt)
        }
        val bitmap = image.asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun brightness(bitmap: Bitmap, x: Int, y: Int): Int = android.graphics.Color.red(bitmap.getPixel(x, y))

    /** Where along the top edge the rim is brightest. */
    private fun brightestOnTopEdge(bitmap: Bitmap): Int =
        (120 until width - 120).maxByOrNull { brightness(bitmap, it, 1) }!!

    @Test
    fun `at rest the light sits in the middle of the top edge`() {
        assertEquals(Offset(100f, 0f), glintCenter(Offset.Zero, 200f, 50f))
        val bitmap = render(Offset.Zero, "glint-rest")
        assertEquals(width / 2f, brightestOnTopEdge(bitmap).toFloat(), 40f)
        assertTrue("the rim must light up", brightness(bitmap, width / 2, 1) > 60)
        assertTrue("the slab itself stays almost clear", brightness(bitmap, width / 2, height / 2) < 30)
    }

    @Test
    fun `tilting slides the light along the rim, with a fainter twin opposite`() {
        val left = render(Offset(-0.8f, 0f), "glint-left")
        val right = render(Offset(0.8f, 0f), "glint-right")
        assertTrue(brightestOnTopEdge(left) < width * 0.3f)
        assertTrue(brightestOnTopEdge(right) > width * 0.7f)
        // The twin of a light on the top left is on the bottom right, and weaker.
        val twin = brightness(left, (width * 0.9f).toInt(), height - 2)
        val light = brightness(left, (width * 0.1f).toInt(), 1)
        assertTrue("twin $twin must show", twin > 15)
        assertTrue("twin $twin must be fainter than the light $light", twin < light)
    }

    @Test
    fun `nothing is drawn outside the glass`() {
        val bitmap = render(Offset(-1f, 0f), "glint-corner")
        assertEquals("the corner outside the rounded shape stays untouched", 0, brightness(bitmap, 2, 2))
    }
}
