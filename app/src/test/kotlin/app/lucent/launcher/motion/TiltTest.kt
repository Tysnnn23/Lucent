package app.lucent.launcher.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

class TiltFilterTest {
    private val g = 9.81f
    private var clock = 0L

    /** Feeds the same reading for [millis], as a sensor would, and tells if anything moved. */
    private fun TiltFilter.hold(x: Float, y: Float, z: Float, millis: Int = 600): Boolean {
        var moved = false
        repeat(millis / 60) {
            clock += 60_000_000
            if (add(x * g, y * g, z * g, clock)) moved = true
        }
        return moved
    }

    @Test
    fun `held upright the light is at rest`() {
        val filter = TiltFilter()
        filter.hold(0f, 0.6f, 0.8f)
        assertEquals(0f, filter.x, 0.05f)
        assertEquals(0f, filter.y, 0.05f)
    }

    @Test
    fun `the light slides towards the raised side`() {
        val filter = TiltFilter()
        filter.hold(0f, 0.6f, 0.8f)
        // The right edge drops: gravity now pulls along the phone's right.
        assertTrue(filter.hold(-0.2f, 0.6f, 0.77f))
        assertTrue("light goes left", filter.x < -0.4f)
        // Laid flatter: the light comes down.
        filter.hold(0f, 0.3f, 0.95f)
        assertTrue("light goes down", filter.y > 0.5f)
    }

    @Test
    fun `the light stops at the edge however far the phone is tilted`() {
        val filter = TiltFilter()
        filter.hold(-1f, 0f, 0f)
        assertEquals(-1f, filter.x, 0f)
        filter.hold(1f, 0f, 0f)
        assertEquals(1f, filter.x, 0f)
    }

    @Test
    fun `a still phone and a trembling hand report nothing`() {
        val filter = TiltFilter()
        filter.hold(0.1f, 0.6f, 0.79f)
        assertFalse("nothing moves, nothing is reported", filter.hold(0.1f, 0.6f, 0.79f, millis = 3000))
        val x = filter.x
        // Under a degree of tremor.
        assertFalse(filter.hold(0.105f, 0.603f, 0.79f))
        assertFalse(filter.hold(0.096f, 0.598f, 0.79f))
        assertEquals(x, filter.x, 0f)
    }

    @Test
    fun `a single wild reading does not throw the light across the glass`() {
        val filter = TiltFilter()
        filter.hold(0f, 0.6f, 0.8f)
        clock += 5_000_000
        filter.add(-g, 0f, 0f, clock)
        assertTrue("one sample in 5 ms barely counts", filter.x > -0.2f)
    }

    @Test
    fun `free fall is not an orientation`() {
        assertFalse(TiltFilter().add(0f, 0f, 0f, 1))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TiltSensorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    @Test
    fun `a phone that cannot tell how it is held offers no reflections`() {
        assertFalse(TiltSensor(context).available)
    }

    @Test
    fun `tilting the phone is reported while listening, and not after`() {
        shadowOf(manager).addSensor(ShadowSensor.newInstance(Sensor.TYPE_GRAVITY))
        val sensor = TiltSensor(context)
        assertTrue(sensor.available)
        val seen = ArrayList<Pair<Float, Float>>()
        sensor.start { x, y -> seen += x to y }

        val gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        fun send(x: Float, y: Float, z: Float, atMillis: Long) {
            val event = SensorEventBuilder.newBuilder(gravity, floatArrayOf(x, y, z))
                .setTimestamp(atMillis * 1_000_000)
                .build()
            shadowOf(manager).sendSensorEventToListeners(event)
        }
        send(0f, 5.9f, 7.8f, 0)
        for (step in 1..10) send(-3f, 5.9f, 7.2f, step * 60L)
        assertTrue("the tilt must be reported", seen.isNotEmpty())
        assertTrue("light to the left", seen.last().first < -0.5f)

        sensor.stop()
        val before = seen.size
        for (step in 11..20) send(3f, 5.9f, 7.2f, step * 60L)
        assertEquals("nothing is reported once stopped", before, seen.size)
    }
}
