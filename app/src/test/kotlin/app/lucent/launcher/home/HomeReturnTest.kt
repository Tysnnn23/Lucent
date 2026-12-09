package app.lucent.launcher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeReturnTest {
    @Test
    fun `every icon starts unlanded and ends landed, wherever it is`() {
        for (distance in listOf(0f, 0.3f, 1f, 4f)) {
            assertEquals(0f, waveProgress(0f, distance), 0f)
            assertEquals(1f, waveProgress(1f, distance), 0f)
        }
    }

    @Test
    fun `icons further from the origin land later`() {
        for (step in 1..9) {
            val progress = step / 10f
            val near = waveProgress(progress, 0f)
            val middle = waveProgress(progress, 0.5f)
            val far = waveProgress(progress, 1f)
            assertTrue("at $progress", near >= middle && middle >= far)
        }
        assertTrue("the nearest icon moves at once", waveProgress(0.05f, 0f) > 0f)
        assertEquals("the furthest waits its turn", 0f, waveProgress(WAVE_SPREAD * 0.9f, 1f), 0f)
    }

    @Test
    fun `a landing never runs backwards while the wave advances`() {
        for (distance in listOf(0f, 0.4f, 1f)) {
            var last = 0f
            for (step in 0..100) {
                val now = waveProgress(step / 100f, distance)
                assertTrue(now >= last)
                last = now
            }
        }
    }

    @Test
    fun `the spring's overshoot reaches every icon alike`() {
        assertEquals(1.04f, waveProgress(1.04f, 0f), 0f)
        assertEquals(1.04f, waveProgress(1.04f, 1f), 0f)
    }
}
