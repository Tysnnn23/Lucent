package app.lucent.launcher.icons

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconToneTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val green = 0xFF21C45A.toInt()

    private fun glyph(color: Int, opaque: Int = 30) = IntArray(100) { if (it < opaque) color else 0 }

    @Test
    fun `colours survive the trip through hue, saturation and value`() {
        for (color in listOf(green, 0xFF3366CC.toInt(), 0xFFE0A030.toInt(), white, black, 0xFF808080.toInt())) {
            val (h, s, v) = IconTone.toHsv(color)
            val back = IconTone.hsv(h, s, v)
            for (shift in listOf(16, 8, 0)) {
                assertTrue(
                    "channel of #${Integer.toHexString(color)}",
                    abs(((color shr shift) and 0xFF) - ((back shr shift) and 0xFF)) <= 1,
                )
            }
        }
    }

    @Test
    fun `a tint keeps dark dark and light light, in the chosen colour`() {
        val dark = IconTone.tintShade(0.05f, 212f)
        val light = IconTone.tintShade(0.95f, 212f)
        assertTrue(IconTone.luminance(dark) < 0.12f)
        assertTrue(IconTone.luminance(light) > 0.7f)
        assertEquals(212f, IconTone.toHsv(dark).first, 3f)
        assertEquals(212f, IconTone.toHsv(light).first, 3f)
        // Brightness never goes backwards, or shapes inside an icon would swap places.
        val ramp = (0..20).map { IconTone.luminance(IconTone.tintShade(it / 20f, 30f)) }
        assertEquals(ramp.sorted(), ramp)
    }

    @Test
    fun `tinting keeps transparency`() {
        val pixels = intArrayOf(0, 0x80FF0000.toInt(), green)
        IconTone.tint(pixels, 120f)
        assertEquals(0, pixels[0])
        assertEquals(0x80, pixels[1] ushr 24)
        assertEquals(0xFF, pixels[2] ushr 24)
        assertEquals(120f, IconTone.toHsv(pixels[2]).first, 3f)
    }

    @Test
    fun `a white glyph takes its background's colour, a dark one turns white, a picture is left alone`() {
        assertEquals(IconTone.Glyph.Colour, IconTone.classifyGlyph(glyph(white)))
        assertEquals(IconTone.Glyph.Whiten, IconTone.classifyGlyph(glyph(0xFF202020.toInt())))
        assertEquals(IconTone.Glyph.Keep, IconTone.classifyGlyph(glyph(green)))
        assertEquals(IconTone.Glyph.Keep, IconTone.classifyGlyph(glyph(0xFF808080.toInt())))
        assertEquals(IconTone.Glyph.Keep, IconTone.classifyGlyph(IntArray(100)))
    }

    @Test
    fun `the glyph on a dark plate reads, whatever the background was`() {
        // A deep blue would be lost on a dark plate: it is brightened, and stays blue.
        val fromNavy = IconTone.glyphColour(0xFF10206A.toInt())
        assertTrue(IconTone.toHsv(fromNavy).third > 0.9f)
        assertEquals(IconTone.toHsv(0xFF10206A.toInt()).first, IconTone.toHsv(fromNavy).first, 3f)
        // Grey and white backgrounds have no colour to give.
        assertEquals(IconTone.GLYPH_WHITE, IconTone.glyphColour(0xFFEEEEEE.toInt()))
        assertEquals(IconTone.GLYPH_WHITE, IconTone.glyphColour(0xFF707070.toInt()))
    }

    @Test
    fun `the dark plate is dark for any background, lighter at the top`() {
        for (background in listOf(white, green, 0xFFFFE000.toInt(), black)) {
            val (top, bottom) = IconTone.darkPlate(background)
            assertTrue(IconTone.luminance(top) < 0.25f)
            assertTrue(IconTone.luminance(top) > IconTone.luminance(bottom))
        }
    }

    @Test
    fun `a glyph tinted for a dark plate is bright whether it was light, dark or coloured`() {
        for (color in listOf(white, 0xFF181818.toInt(), green, 0xFF10206A.toInt())) {
            val pixels = glyph(color)
            IconTone.tintGlyph(pixels, 40f)
            assertTrue("#${Integer.toHexString(color)}", IconTone.luminance(pixels[0]) > 0.6f)
            assertEquals(40f, IconTone.toHsv(pixels[0]).first, 3f)
            assertEquals("nothing appears where there was nothing", 0, pixels[99])
        }
        // A dark glyph with a lighter detail: the body becomes the bright part.
        val shaded = IntArray(100) {
            if (it < 30) {
                0xFF101010.toInt()
            } else if (it < 36) {
                0xFF606060.toInt()
            } else {
                0
            }
        }
        IconTone.tintGlyph(shaded, 40f)
        assertTrue(IconTone.luminance(shaded[0]) > IconTone.luminance(shaded[32]))
        assertTrue(IconTone.luminance(shaded[32]) > 0.25f)
    }

    @Test
    fun `coverage tells a glyph from a full picture`() {
        assertEquals(0.3f, IconTone.coverage(glyph(white)), 0.001f)
        assertEquals(1f, IconTone.coverage(IntArray(10) { white }), 0.001f)
        assertEquals(0f, IconTone.coverage(IntArray(0)), 0.001f)
        assertTrue(IconTone.isGlyph(glyph(white)))
        assertTrue("the whole picture is no glyph", !IconTone.isGlyph(IntArray(10) { white }))
        assertTrue("nor is a veil with nothing solid in it", !IconTone.isGlyph(IntArray(10) { 0x33FFFFFF }))
    }

    @Test
    fun `the tint moves in steps and one step is one look`() {
        assertEquals(210f, IconStyle.snapHue(212f), 0.001f)
        assertEquals(0f, IconStyle.snapHue(359f), 0.001f)
        assertEquals(IconStyle(tintHue = 10f).cacheKey, IconStyle(tintHue = 200f).cacheKey)
        assertTrue(IconStyle(IconMode.Tinted, 10f).cacheKey != IconStyle(IconMode.Tinted, 200f).cacheKey)
        assertTrue(IconStyle(pack = "a.pack").cacheKey != IconStyle().cacheKey)
    }
}
