package app.lucent.launcher.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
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
class IconRendererTest {
    private val tile = Color.rgb(32, 96, 208)

    private fun close(a: Int, b: Int, tolerance: Int = 70) = abs(Color.red(a) - Color.red(b)) < tolerance &&
        abs(Color.green(a) - Color.green(b)) < tolerance &&
        abs(Color.blue(a) - Color.blue(b)) < tolerance

    /** An old-style icon: a rounded tile drawn with a transparent margin around it. */
    private fun legacyTile(): BitmapDrawable {
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRoundRect(
            24f,
            24f,
            168f,
            168f,
            30f,
            30f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tile
            },
        )
        return BitmapDrawable(ApplicationProvider.getApplicationContext<android.content.Context>().resources, bitmap)
    }

    @Test
    fun `an old-style tile icon fills the silhouette with no border around it`() {
        val result = IconRenderer.render(legacyTile(), 180, Density(3f))
        val icon = result.bitmap
        assertEquals(180, icon.width)
        // Along the middle of each side, right at the edge, the tile's colour must show: a
        // lighter plate there would be the border this guards against.
        for ((x, y) in listOf(90 to 6, 90 to 173, 6 to 90, 173 to 90, 90 to 90)) {
            val pixel = icon.getPixel(x, y)
            assertEquals("opaque at $x,$y", 255, Color.alpha(pixel))
            assertTrue("tile colour at $x,$y, got #${Integer.toHexString(pixel)}", close(pixel, tile))
        }
        assertTrue("the edge colour is the tile's", close(result.color, tile, tolerance = 12))
        assertEquals("corners are cut by the silhouette", 0, Color.alpha(icon.getPixel(1, 1)))
    }
}
