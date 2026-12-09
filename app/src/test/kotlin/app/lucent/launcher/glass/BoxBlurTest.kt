package app.lucent.launcher.glass

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxBlurTest {
    private fun opaque(gray: Int) = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray

    @Test
    fun `a flat image stays flat`() {
        val pixels = IntArray(16 * 12) { 0xFF336699.toInt() }
        BoxBlur.blur(pixels, 16, 12, radius = 3)
        assertTrue(pixels.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun `radius zero is a no-op`() {
        val original = IntArray(9) { opaque(it * 20) }
        val pixels = original.copyOf()
        BoxBlur.blur(pixels, 3, 3, radius = 0)
        assertArrayEquals(original, pixels)
    }

    @Test
    fun `a bright dot spreads symmetrically and dims`() {
        val w = 21
        val h = 21
        val pixels = IntArray(w * h) { opaque(0) }
        pixels[10 * w + 10] = opaque(255)
        BoxBlur.blur(pixels, w, h, radius = 2)

        fun gray(x: Int, y: Int) = pixels[y * w + x] and 0xFF
        assertTrue("centre dimmed", gray(10, 10) < 255)
        assertTrue("energy reached the neighbours", gray(12, 10) > 0)
        assertEquals("horizontal symmetry", gray(8, 10), gray(12, 10))
        assertEquals("vertical symmetry", gray(10, 8), gray(10, 12))
        assertEquals("far pixels untouched", 0, gray(0, 0))
        assertTrue("peak stays at the centre", gray(10, 10) >= gray(11, 10))
    }

    @Test
    fun `opaque images stay opaque`() {
        val pixels = IntArray(8 * 8) { opaque((it * 37) % 256) }
        BoxBlur.blur(pixels, 8, 8, radius = 2)
        assertTrue(pixels.all { it ushr 24 == 0xFF })
    }

    @Test
    fun `a hard edge becomes a monotonic ramp`() {
        val w = 20
        val pixels = IntArray(w) { if (it < w / 2) opaque(0) else opaque(200) }
        BoxBlur.blur(pixels, w, 1, radius = 3)
        val grays = pixels.map { it and 0xFF }
        grays.zipWithNext { a, b -> assertTrue("ramp must not go down: $grays", b >= a) }
        assertTrue(grays.first() < 20 && grays.last() > 180)
    }

    @Test
    fun `mismatched dimensions are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { BoxBlur.blur(IntArray(10), 4, 4, radius = 1) }
    }
}
