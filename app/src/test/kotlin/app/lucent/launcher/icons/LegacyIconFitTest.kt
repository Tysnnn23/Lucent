package app.lucent.launcher.icons

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyIconFitTest {
    private val size = 100
    private val blue = 0xFF2060D0.toInt()
    private val red = 0xFFD03020.toInt()

    private fun picture(paint: (x: Int, y: Int) -> Int) = IntArray(size * size) { paint(it % size, it / size) }

    @Test
    fun `a tile with a transparent margin is enlarged to fill the silhouette`() {
        // A square tile occupying the middle 70 percent, as many old icons do.
        val fit = LegacyIconFit.analyse(picture { x, y -> if (x in 15..84 && y in 15..84) blue else 0 }, size)
        assertEquals(LegacyIconFit.Kind.Tile, fit.kind)
        assertEquals("the plate takes the tile's own colour, so no border can show", blue, fit.plate)
        // Where the tile's edges land once the drawable is given the computed bounds.
        val scale = (fit.right - fit.left) / size
        val tileLeft = fit.left + 15 * scale
        val tileRight = fit.left + 85 * scale
        assertTrue("left edge must reach past the silhouette, was $tileLeft", tileLeft <= 0f)
        assertTrue("right edge must reach past the silhouette, was $tileRight", tileRight >= size)
    }

    @Test
    fun `a tile that already fills its square is left almost untouched`() {
        val fit = LegacyIconFit.analyse(picture { _, _ -> blue }, size)
        assertEquals(LegacyIconFit.Kind.Tile, fit.kind)
        assertTrue(abs(fit.left) < 3f && abs(fit.right - size) < 3f)
    }

    @Test
    fun `a disc of one colour becomes a full tile of that colour`() {
        val fit = LegacyIconFit.analyse(
            picture { x, y -> if (hypot(x - 49.5, y - 49.5) <= 40) blue else 0 },
            size,
        )
        assertEquals(LegacyIconFit.Kind.SolidShape, fit.kind)
        assertEquals(blue, fit.plate)
        val scale = (fit.right - fit.left) / size
        assertTrue("the disc must span the whole width", abs(80 * scale - size) < 3f)
    }

    @Test
    fun `a free-form glyph is centred on a neutral plate`() {
        // A thin diagonal stroke: neither a tile nor a solid shape.
        val fit = LegacyIconFit.analyse(picture { x, y -> if (abs(x - y) <= 3 && x in 10..89) red else 0 }, size)
        assertEquals(LegacyIconFit.Kind.Plated, fit.kind)
        assertEquals(LegacyIconFit.NEUTRAL_PLATE, fit.plate)
        val scale = (fit.right - fit.left) / size
        val glyphLeft = fit.left + 10 * scale
        val glyphRight = fit.left + 90 * scale
        assertTrue("the glyph keeps a margin on the plate", glyphLeft > 10f && glyphRight < 90f)
        assertEquals("and is centred", size / 2f, (glyphLeft + glyphRight) / 2f, 1f)
    }

    @Test
    fun `a solid shape with a two-coloured edge is not mistaken for a plain disc`() {
        val fit = LegacyIconFit.analyse(
            picture { x, y -> if (hypot(x - 49.5, y - 49.5) <= 40) (if (x < 50) blue else red) else 0 },
            size,
        )
        assertEquals(LegacyIconFit.Kind.Plated, fit.kind)
    }

    @Test
    fun `an empty picture does not crash`() {
        assertEquals(LegacyIconFit.Kind.Empty, LegacyIconFit.analyse(IntArray(size * size), size).kind)
    }
}
