package app.lucent.launcher.motion

import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LucentSpringsTest {
    @Test
    fun `stiffness matches a unit-mass spring with the given period`() {
        // omega = 2*pi / T, k = omega^2 (mass = 1).
        assertEquals((2 * PI).let { it * it }.toFloat(), LucentSprings.stiffness(1f), 1e-3f)
        assertEquals((4 * PI).let { it * it }.toFloat(), LucentSprings.stiffness(0.5f), 1e-2f)
    }

    @Test
    fun `a shorter response is a stiffer spring`() {
        assertTrue(LucentSprings.stiffness(0.2f) > LucentSprings.stiffness(0.4f))
    }

    @Test
    fun `presets are ordered from quickest to slowest`() {
        val press = LucentSprings.press<Float>().stiffness
        val snappy = LucentSprings.snappy<Float>().stiffness
        val default = LucentSprings.default<Float>().stiffness
        val soft = LucentSprings.soft<Float>().stiffness
        assertTrue(press > snappy && snappy > default && default > soft)
    }

    @Test
    fun `no preset is undamped or overdamped enough to feel dead`() {
        val ratios = listOf(
            LucentSprings.press<Float>().dampingRatio,
            LucentSprings.snappy<Float>().dampingRatio,
            LucentSprings.default<Float>().dampingRatio,
            LucentSprings.soft<Float>().dampingRatio,
            LucentSprings.bouncy<Float>().dampingRatio,
        )
        ratios.forEach { assertTrue("damping $it", it in 0.6f..1f) }
    }

    @Test
    fun `a non-positive response is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { LucentSprings.stiffness(0f) }
    }
}
