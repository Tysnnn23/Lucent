package app.lucent.launcher.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Turns readings of gravity into where the light falls on the glass: a point that slides as
 * the device is tilted, -1..1 each way, (0, 0) when the phone is held upright the usual way.
 *
 * The answer depends only on how the device is held, never on time: a phone that is not moving
 * reports nothing new, so reflections cost nothing while it lies still. Small movements under
 * [deadband] are ignored for the same reason, a hand is never perfectly steady.
 */
class TiltFilter(
    /** Tilt, as a share of gravity, that sends the light all the way to an edge (0.34 ≈ 20°). */
    private val range: Float = 0.34f,
    private val deadband: Float = 0.03f,
    /** Seconds over which readings are averaged; a raw accelerometer shakes with the hand. */
    private val smoothingSeconds: Float = 0.12f,
) {
    var x = 0f
        private set
    var y = 0f
        private set

    private var smoothX = 0f
    private var smoothY = 0f
    private var lastNanos = 0L
    private var started = false

    /**
     * Feeds one reading, in the device's own axes (x to its right, y to its top, z out of the
     * screen). @return true when the light has moved enough to be worth showing.
     */
    fun add(gx: Float, gy: Float, gz: Float, timestampNanos: Long): Boolean {
        val length = sqrt(gx * gx + gy * gy + gz * gz)
        if (length < 1e-3f) return false
        val nx = gx / length
        val ny = gy / length
        if (started) {
            val seconds = ((timestampNanos - lastNanos) / 1e9f).coerceIn(0f, 1f)
            val blend = if (smoothingSeconds <= 0f) 1f else (seconds / smoothingSeconds).coerceAtMost(1f)
            smoothX += (nx - smoothX) * blend
            smoothY += (ny - smoothY) * blend
        } else {
            smoothX = nx
            smoothY = ny
            started = true
        }
        lastNanos = timestampNanos

        // A highlight slides towards the side that is raised: lowering the right edge sends
        // it left, laying the phone flatter sends it down.
        val lightX = (smoothX / range).coerceIn(-1f, 1f)
        val lightY = (-(smoothY - UPRIGHT) / range).coerceIn(-1f, 1f)
        if (abs(lightX - x) < deadband && abs(lightY - y) < deadband) return false
        x = lightX
        y = lightY
        return true
    }

    fun reset() {
        started = false
        x = 0f
        y = 0f
    }

    private companion object {
        /** Share of gravity along the phone's length when it is held to be read (about 37°). */
        const val UPRIGHT = 0.6f
    }
}

/** Reads how the device is tilted, for as long as someone is listening. */
class TiltSensor(context: Context) {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    // The fused gravity sensor is steadier; a plain accelerometer does when there is none.
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val filter = TiltFilter()
    private var listener: SensorEventListener? = null

    /** False on a device with no way of telling how it is held. */
    val available: Boolean get() = sensor != null

    /** Calls [onTilt] on the main thread each time the light has moved. */
    fun start(onTilt: (x: Float, y: Float) -> Unit) {
        val sensor = sensor ?: return
        stop()
        filter.reset()
        val created = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (values.size < 3) return
                if (filter.add(values[0], values[1], values[2], event.timestamp)) onTilt(filter.x, filter.y)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = created
        // The slowest rate that still follows a hand: the spring fills in between readings.
        manager?.registerListener(created, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        listener?.let { manager?.unregisterListener(it) }
        listener = null
    }
}
