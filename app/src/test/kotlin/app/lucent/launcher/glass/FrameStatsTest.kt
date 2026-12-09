package app.lucent.launcher.glass

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameStatsTest {
    private val second = 1_000_000_000L
    private val frame120 = second / 120

    @Test
    fun `fps counts only frames from the last second`() {
        val stats = FrameStats()
        // A burst long ago, then 50 frames spread over the half second before "now".
        for (i in 0 until 30) stats.add(i * frame120, frame120, false)
        val recentStart = 5 * second
        for (i in 0 until 50) stats.add(recentStart + i * 10_000_000L, frame120, false)
        assertEquals(50, stats.fps(nowNanos = recentStart + second / 2))
    }

    @Test
    fun `a steady 120 Hz stream reads as 120 fps`() {
        val stats = FrameStats()
        for (i in 0 until 240) stats.add(i * frame120, frame120, false)
        val now = 239 * frame120 + frame120 / 2
        assertEquals(120, stats.fps(now))
    }

    @Test
    fun `fps is zero when nothing was drawn recently`() {
        val stats = FrameStats()
        for (i in 0 until 120) stats.add(i * frame120, frame120, false)
        assertEquals(0, stats.fps(nowNanos = 10 * second))
    }

    @Test
    fun `p95 ignores the worst five percent`() {
        val stats = FrameStats()
        repeat(96) { stats.add(it.toLong(), 8_000_000, false) }
        repeat(4) { stats.add(100L + it, 40_000_000, true) }
        assertEquals(8f, stats.p95Millis(), 1e-3f)
    }

    @Test
    fun `jank ratio is the share of late frames`() {
        val stats = FrameStats()
        repeat(75) { stats.add(it.toLong(), 8_000_000, false) }
        repeat(25) { stats.add(100L + it, 20_000_000, true) }
        assertEquals(0.25f, stats.jankRatio(), 1e-6f)
    }

    @Test
    fun `old samples are overwritten once capacity is reached`() {
        val stats = FrameStats(capacity = 10)
        repeat(10) { stats.add(it.toLong(), 1_000_000, true) }
        repeat(10) { stats.add(100L + it, 1_000_000, false) }
        assertEquals(0f, stats.jankRatio(), 1e-6f)
    }

    @Test
    fun `empty stats report zeros`() {
        val stats = FrameStats()
        assertEquals(0, stats.fps(second))
        assertEquals(0f, stats.p95Millis(), 0f)
        assertEquals(0f, stats.jankRatio(), 0f)
    }

    @Test
    fun `coming back is timed from the request to the first frame shown`() {
        // Asked at 1 s; the first frame was due at 1.020 s and took 14 ms to produce.
        assertEquals(34f, returnDelayMillis(1_000_000_000, 1_020_000_000, 14_000_000), 1e-3f)
        assertEquals("never negative", 0f, returnDelayMillis(2_000_000_000, 1_000_000_000, 0), 0f)
    }
}
