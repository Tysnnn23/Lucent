package app.lucent.launcher.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSpecTest {
    private fun spec(
        transparency: Float,
        quality: GlassQuality = GlassQuality.Full,
        dark: Boolean = true,
        role: GlassRole = GlassRole.Regular,
        reduce: Boolean = false,
    ) = glassSpec(GlassSettings(transparency = transparency, reduceTransparency = reduce), quality, dark, role)

    private val steps = (0..20).map { it / 20f }

    @Test
    fun `the slider goes monotonically from clear to tinted for every role`() {
        for (role in GlassRole.entries) {
            val specs = steps.map { spec(it, role = role) }
            specs.zipWithNext { a, b ->
                assertTrue("blur must not decrease ($role)", b.blurRadiusDp >= a.blurRadiusDp)
                assertTrue("tint must not decrease ($role)", b.tintAlpha >= a.tintAlpha)
                assertTrue("refraction must not increase ($role)", b.refractionAmountDp <= a.refractionAmountDp)
            }
            assertTrue("the ends must differ ($role)", specs.last().tintAlpha > specs.first().tintAlpha + 0.2f)
        }
    }

    @Test
    fun `ultra clear glass is nearly untinted and barely blurred`() {
        val clear = spec(0f)
        assertTrue(clear.tintAlpha < 0.06f)
        assertTrue(clear.blurRadiusDp < 3f)
        assertTrue("clear glass still refracts", clear.refractionAmountDp > 20f)
    }

    @Test
    fun `out of range slider values are clamped`() {
        assertEquals(spec(0f), spec(-3f))
        assertEquals(spec(1f), spec(7f))
    }

    @Test
    fun `text surfaces stay legible even at ultra clear`() {
        val panel = spec(0f, role = GlassRole.Thick)
        assertTrue(panel.tintAlpha >= 0.4f)
        assertTrue(panel.blurRadiusDp >= 10f)
        // A sheet of text is frosted more than a dock at any setting, and coloured less.
        for (t in steps) {
            assertTrue(spec(t, role = GlassRole.Thick).blurRadiusDp > spec(t).blurRadiusDp)
            assertTrue(spec(t, role = GlassRole.Thick).saturation <= spec(t).saturation)
        }
    }

    @Test
    fun `both live tiers keep the lens, and only the full one splits the light`() {
        val full = spec(0.3f, GlassQuality.Full)
        val lite = spec(0.3f, GlassQuality.Lite)
        assertFalse(lite.static)
        assertEquals(full.refractionHeightDp, lite.refractionHeightDp)
        assertEquals(full.refractionAmountDp, lite.refractionAmountDp)
        assertTrue(lite.refractionHeightDp > 0f && lite.edgeGlow > 0f && lite.edgeShade > 0f)
        assertTrue(full.dispersion > 0f)
        assertEquals(0f, lite.dispersion)
    }

    @Test
    fun `glass without its lens keeps everything else`() {
        val lite = spec(0.3f, GlassQuality.Lite)
        val flat = lite.withoutLens()
        assertEquals(
            0f,
            flat.refractionHeightDp + flat.refractionAmountDp + flat.dispersion + flat.edgeGlow + flat.edgeShade,
        )
        assertEquals(lite.blurRadiusDp, flat.blurRadiusDp)
        assertEquals(lite.tintAlpha, flat.tintAlpha)
        assertEquals(lite.highlightAlpha, flat.highlightAlpha)
    }

    @Test
    fun `the static tier does no live work and compensates with tint`() {
        val live = spec(0.3f, GlassQuality.Lite)
        val static = spec(0.3f, GlassQuality.Static)
        assertTrue(static.static)
        assertEquals(0f, static.blurRadiusDp)
        assertEquals(0f, static.refractionHeightDp)
        assertTrue(static.tintAlpha > live.tintAlpha)
    }

    @Test
    fun `reduce transparency wins over everything and is near opaque`() {
        for (quality in GlassQuality.entries) {
            val reduced = spec(0f, quality, reduce = true)
            assertTrue(reduced.static)
            assertTrue(reduced.tintAlpha >= 0.85f)
            assertEquals(0f, reduced.refractionHeightDp)
        }
    }

    @Test
    fun `dark mode tints towards black and light mode towards white`() {
        assertTrue(spec(0.5f, dark = true).tintLuminance < 0.2f)
        assertEquals(1f, spec(0.5f, dark = false).tintLuminance)
    }

    @Test
    fun `every alpha stays within range across the whole slider`() {
        for (role in GlassRole.entries) {
            for (quality in GlassQuality.entries) {
                for (t in steps) {
                    val s = spec(t, quality, role = role)
                    assertTrue(s.tintAlpha in 0f..1f)
                    assertTrue(s.highlightAlpha in 0f..1f)
                    assertTrue(s.shadowAlpha in 0f..1f)
                }
            }
        }
    }
}
