package app.lucent.launcher.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import java.io.File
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

    /** A modern icon: a glyph (a disc) on a flat background, optionally with a symbol for tinting. */
    private fun adaptive(background: Int, glyph: Int, monochrome: Boolean = false): AdaptiveIconDrawable {
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources

        fun disc(color: Int, radius: Float): BitmapDrawable {
            val bitmap = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawCircle(108f, 108f, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            return BitmapDrawable(resources, bitmap)
        }
        val symbol = if (monochrome) disc(Color.BLACK, 30f) else null
        return AdaptiveIconDrawable(ColorDrawable(background), disc(glyph, 40f), symbol)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val folder = File("build/screenshots").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun luminance(pixel: Int) = IconTone.luminance(pixel)

    private fun hue(pixel: Int) = IconTone.toHsv(pixel).first

    private val orange = Color.rgb(240, 120, 20)

    @Test
    fun `the light look is the icon as its app drew it`() {
        val icon = IconRenderer.render(adaptive(orange, Color.WHITE), 180, Density(3f)).bitmap
        save(icon, "icon-light")
        assertTrue(close(icon.getPixel(90, 20), orange, tolerance = 30))
        assertTrue(luminance(icon.getPixel(90, 90)) > 0.9f)
    }

    @Test
    fun `the dark look puts a white glyph on a dark plate in its background's colour`() {
        val result = IconRenderer.render(adaptive(orange, Color.WHITE), 180, Density(3f), IconStyle(IconMode.Dark))
        val icon = result.bitmap
        save(icon, "icon-dark-white-glyph")
        assertTrue("dark plate", luminance(icon.getPixel(90, 20)) < 0.2f)
        val glyph = icon.getPixel(90, 90)
        assertTrue("the glyph is bright", luminance(glyph) > 0.4f)
        assertEquals("and orange", hue(orange), hue(glyph), 6f)
        assertTrue("the edge colour is the plate's", luminance(result.color) < 0.2f)
        assertEquals("corners are still cut", 0, Color.alpha(icon.getPixel(1, 1)))
    }

    @Test
    fun `the dark look turns a dark glyph white and leaves a coloured one alone`() {
        val dark = IconRenderer.render(
            adaptive(Color.WHITE, Color.rgb(20, 20, 24)),
            180,
            Density(3f),
            IconStyle(IconMode.Dark),
        ).bitmap
        save(dark, "icon-dark-dark-glyph")
        assertTrue(luminance(dark.getPixel(90, 20)) < 0.2f)
        assertTrue(luminance(dark.getPixel(90, 90)) > 0.85f)

        val green = Color.rgb(40, 190, 90)
        val coloured = IconRenderer.render(
            adaptive(Color.WHITE, green),
            180,
            Density(3f),
            IconStyle(IconMode.Dark),
        ).bitmap
        save(coloured, "icon-dark-colour-glyph")
        assertTrue(luminance(coloured.getPixel(90, 20)) < 0.2f)
        assertTrue(close(coloured.getPixel(90, 90), green, tolerance = 30))
    }

    @Test
    fun `the dark look leaves icons that are one whole picture as they are`() {
        val picture = AdaptiveIconDrawable(ColorDrawable(Color.WHITE), ColorDrawable(orange))
        val icon = IconRenderer.render(picture, 180, Density(3f), IconStyle(IconMode.Dark)).bitmap
        assertTrue(close(icon.getPixel(90, 90), orange, tolerance = 30))
        val legacy = IconRenderer.render(legacyTile(), 180, Density(3f), IconStyle(IconMode.Dark)).bitmap
        assertTrue(close(legacy.getPixel(90, 90), tile))
    }

    @Test
    fun `the tinted look draws an app's own symbol in the tint on a near-black plate`() {
        val style = IconStyle(IconMode.Tinted, tintHue = 280f)
        val result = IconRenderer.render(adaptive(orange, Color.WHITE, monochrome = true), 180, Density(3f), style)
        val icon = result.bitmap
        save(icon, "icon-tinted-symbol")
        assertTrue(luminance(icon.getPixel(90, 20)) < 0.1f)
        val symbol = icon.getPixel(90, 90)
        assertTrue(luminance(symbol) > 0.6f)
        assertEquals(280f, hue(symbol), 6f)
        // The symbol is smaller than the full glyph: where only the glyph reached, the plate.
        assertTrue(luminance(icon.getPixel(90, 90 - 44)) < 0.1f)
    }

    @Test
    fun `the tinted look redraws an icon without a symbol, and an old-style one, in shades of the tint`() {
        val style = IconStyle(IconMode.Tinted, tintHue = 150f)
        // A dark glyph on a white background would make a pale tile if tinted as it is: it gets
        // the dark plate of every tinted icon, and its glyph the bright shade.
        val modern = IconRenderer.render(adaptive(Color.WHITE, Color.rgb(20, 40, 120)), 180, Density(3f), style).bitmap
        save(modern, "icon-tinted-glyph")
        assertTrue(luminance(modern.getPixel(90, 20)) < 0.1f)
        assertTrue(luminance(modern.getPixel(90, 90)) > 0.7f)
        assertEquals(150f, hue(modern.getPixel(90, 90)), 8f)

        val picture = AdaptiveIconDrawable(ColorDrawable(Color.WHITE), ColorDrawable(orange))
        val whole = IconRenderer.render(picture, 180, Density(3f), style).bitmap
        assertEquals(150f, hue(whole.getPixel(90, 90)), 8f)

        val result = IconRenderer.render(legacyTile(), 180, Density(3f), style)
        save(result.bitmap, "icon-tinted-legacy")
        assertEquals(150f, hue(result.bitmap.getPixel(90, 90)), 8f)
        assertEquals("the edge colour follows the tint", 150f, hue(result.color), 8f)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(1, 1)))
    }
}
