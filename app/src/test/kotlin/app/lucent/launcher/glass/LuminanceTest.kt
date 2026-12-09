package app.lucent.launcher.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LuminanceTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test
    fun `average luminance spans black to white`() {
        assertEquals(0f, Luminance.average(intArrayOf(black, black)), 1e-4f)
        assertEquals(1f, Luminance.average(intArrayOf(white, white)), 1e-4f)
        assertEquals(0.5f, Luminance.average(intArrayOf(black, white)), 1e-4f)
        assertEquals(0f, Luminance.average(IntArray(0)), 0f)
    }

    @Test
    fun `green weighs more than red and blue`() {
        val red = Luminance.average(intArrayOf(0xFFFF0000.toInt()))
        val green = Luminance.average(intArrayOf(0xFF00FF00.toInt()))
        val blue = Luminance.average(intArrayOf(0xFF0000FF.toInt()))
        assertTrue(green > red && red > blue)
    }

    @Test
    fun `clear glass over a dark wallpaper wants light glyphs in either theme`() {
        for (dark in listOf(true, false)) {
            val spec = glassSpec(GlassSettings(transparency = 0f), GlassQuality.Full, dark, GlassRole.Thin)
            assertTrue(Luminance.prefersLightContent(Luminance.ofSurface(backdrop = 0.05f, spec)))
        }
    }

    @Test
    fun `clear glass over a bright wallpaper wants dark glyphs in either theme`() {
        for (dark in listOf(true, false)) {
            val spec = glassSpec(GlassSettings(transparency = 0f), GlassQuality.Full, dark, GlassRole.Thin)
            assertFalse(Luminance.prefersLightContent(Luminance.ofSurface(backdrop = 0.95f, spec)))
        }
    }

    @Test
    fun `a heavy tint dominates the wallpaper`() {
        val darkGlass = glassSpec(GlassSettings(reduceTransparency = true), GlassQuality.Full, true, GlassRole.Regular)
        val lightGlass =
            glassSpec(GlassSettings(reduceTransparency = true), GlassQuality.Full, false, GlassRole.Regular)
        assertTrue(Luminance.prefersLightContent(Luminance.ofSurface(backdrop = 0.95f, darkGlass)))
        assertFalse(Luminance.prefersLightContent(Luminance.ofSurface(backdrop = 0.05f, lightGlass)))
    }

    @Test
    fun `a picture is measured row by row`() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        // Two bright rows over two dark ones, three pixels wide.
        val pixels = IntArray(12) { if (it < 6) white else black }
        val rows = Luminance.rows(pixels, width = 3, height = 4)
        assertEquals(listOf(1f, 1f, 0f, 0f), rows.toList())
        assertEquals("the top half is bright", 1f, Luminance.band(rows, 0f, 0.49f), 0f)
        assertEquals("the bottom half is dark", 0f, Luminance.band(rows, 0.5f, 1f), 0f)
        assertEquals("across both it is in between", 0.5f, Luminance.band(rows, 0f, 1f), 0f)
    }

    @Test
    fun `a band thinner than a row, or off the picture, still has an answer`() {
        val rows = floatArrayOf(0.2f, 0.8f)
        assertEquals(0.8f, Luminance.band(rows, 0.6f, 0.61f), 0f)
        assertEquals(0.2f, Luminance.band(rows, -3f, 0f), 0f)
        assertEquals(0.8f, Luminance.band(rows, 1f, 9f), 0f)
        assertEquals(0f, Luminance.band(FloatArray(0), 0f, 1f), 0f)
    }
}
