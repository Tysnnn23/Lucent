package app.lucent.launcher.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallaxTest {
    @Test
    fun `the wallpaper is centred on the middle page`() {
        assertEquals(0f, Parallax.offsetDp(position = 1f, center = 1f), 0f)
        assertEquals(0f, Parallax.offsetDp(position = 0f, center = 0f), 0f)
    }

    @Test
    fun `it moves against the swipe, one step a page`() {
        assertEquals(Parallax.STEP_DP, Parallax.offsetDp(position = 0f, center = 1f), 1e-4f)
        assertEquals(-Parallax.STEP_DP, Parallax.offsetDp(position = 2f, center = 1f), 1e-4f)
        assertEquals(-Parallax.STEP_DP / 2f, Parallax.offsetDp(position = 1.5f, center = 1f), 1e-4f)
    }

    @Test
    fun `with many pages the first and the last still fit, and every page moves it`() {
        val center = 4.5f
        val first = Parallax.offsetDp(0f, center)
        val last = Parallax.offsetDp(9f, center)
        assertTrue(first < Parallax.MAX_DP && last > -Parallax.MAX_DP)
        assertEquals(first, -last, 1e-4f)
        var previous = first
        for (page in 1..9) {
            val now = Parallax.offsetDp(page.toFloat(), center)
            assertTrue("page $page must move the wallpaper", now < previous)
            previous = now
        }
    }

    @Test
    fun `past the ends it never shows its edge`() {
        for (position in listOf(-3f, -0.4f, 5.4f, 40f)) {
            val offset = Parallax.offsetDp(position, center = 2.5f)
            assertTrue(offset in -Parallax.MAX_DP..Parallax.MAX_DP)
        }
    }
}
