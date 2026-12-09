package app.lucent.launcher.glass

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityGovernorTest {
    private fun governor(initial: GlassQuality = GlassQuality.Full) = QualityGovernor(
        initial = initial,
        windowSize = 10,
        settleFrames = 3,
        downgradeJankRatio = 0.3f,
        cleanJankRatio = 0.0f,
        upgradeAfterCleanFrames = 20,
        probationFrames = 30,
    )

    private fun QualityGovernor.feed(count: Int, janky: Boolean) = repeat(count) { onFrame(janky) }

    @Test
    fun `smooth frames keep the full tier`() {
        val g = governor()
        g.feed(500, janky = false)
        assertEquals(GlassQuality.Full, g.quality)
    }

    @Test
    fun `nothing is decided before the window is full`() {
        val g = governor()
        g.feed(9, janky = true)
        assertEquals(GlassQuality.Full, g.quality)
    }

    @Test
    fun `sustained jank steps down one tier at a time and stops at static`() {
        val g = governor()
        g.feed(10, janky = true)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        // 3 settling frames are ignored, then a fresh window must fill.
        g.feed(3 + 9, janky = true)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        g.feed(1, janky = true)
        assertEquals(GlassQuality.Static, g.quality)
        g.feed(200, janky = true)
        assertEquals(GlassQuality.Static, g.quality)
    }

    @Test
    fun `an isolated hitch does not change the tier`() {
        val g = governor()
        g.feed(50, janky = false)
        g.feed(2, janky = true)
        g.feed(50, janky = false)
        assertEquals(GlassQuality.Full, g.quality)
    }

    @Test
    fun `a long clean run earns one tier back`() {
        val g = governor(initial = GlassQuality.NoRefraction)
        // Window (10) fills, then 20 clean evaluations are needed.
        g.feed(10 + 18, janky = false)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        g.feed(2, janky = false)
        assertEquals(GlassQuality.Full, g.quality)
    }

    @Test
    fun `a tier that fails right after being tried is ruled out for good`() {
        val g = governor(initial = GlassQuality.NoRefraction)
        g.feed(10 + 20, janky = false)
        assertEquals(GlassQuality.Full, g.quality)

        // Full cannot hold: jank within the probation period.
        g.feed(3 + 10, janky = true)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        assertEquals(GlassQuality.NoRefraction, g.ceiling)

        // However clean things get, Full is never offered again this session.
        g.feed(5_000, janky = false)
        assertEquals(GlassQuality.NoRefraction, g.quality)
    }

    @Test
    fun `a tier that survives probation can be retried after a later failure`() {
        val g = governor(initial = GlassQuality.NoRefraction)
        g.feed(10 + 20, janky = false)
        assertEquals(GlassQuality.Full, g.quality)
        // Survive well past the 30-frame probation.
        g.feed(3 + 200, janky = false)
        // Three late frames out of ten reach the 30 % threshold.
        g.feed(3, janky = true)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        assertEquals("ceiling untouched", GlassQuality.Full, g.ceiling)
        g.feed(3 + 10 + 20, janky = false)
        assertEquals(GlassQuality.Full, g.quality)
    }

    @Test
    fun `jank that continues after a step down keeps stepping down`() {
        val g = governor()
        g.feed(3, janky = false)
        g.feed(7, janky = true)
        assertEquals(GlassQuality.NoRefraction, g.quality)
        // Settling frames are forgiven, but the cheaper tier is judged on its own frames.
        g.feed(3 + 10, janky = true)
        assertEquals(GlassQuality.Static, g.quality)
    }

    @Test
    fun `jank ratio reflects the sliding window`() {
        val g = governor()
        g.feed(8, janky = false)
        g.feed(2, janky = true)
        assertEquals(0.2f, g.jankRatio, 1e-6f)
    }

    @Test
    fun `reset forgets history`() {
        val g = governor()
        g.feed(9, janky = true)
        g.reset()
        g.feed(9, janky = true)
        assertEquals("window had to refill after reset", GlassQuality.Full, g.quality)
    }
}
