package app.lucent.launcher.glass

/** A snapshot of recent rendering performance, for the on-screen meter. */
data class FrameReport(
    /** Frames presented during the last second; 0 when the screen is idle. */
    val fps: Int = 0,
    /** 95th percentile of total frame time over the recent window, in milliseconds. */
    val p95Millis: Float = 0f,
    /** Share of recent frames that missed their deadline, 0..1. */
    val jankRatio: Float = 0f,
    val refreshRate: Int = 0,
    val quality: GlassQuality = GlassQuality.Full,
    /**
     * How long the home screen last took to be back on screen, from the moment the system
     * asked for it to its first frame being shown; 0 until it has come back once.
     */
    val returnMillis: Float = 0f,
)

/**
 * Time from the system bringing the screen back at [startNanos] to the frame scheduled for
 * [intendedVsyncNanos], which took [totalNanos] to produce, being shown.
 */
fun returnDelayMillis(startNanos: Long, intendedVsyncNanos: Long, totalNanos: Long): Float =
    ((intendedVsyncNanos + totalNanos - startNanos) / 1_000_000f).coerceAtLeast(0f)

/**
 * Rolling frame statistics. Not thread safe: call from the frame-metrics thread only.
 */
class FrameStats(private val capacity: Int = 240) {
    private val vsync = LongArray(capacity)
    private val duration = LongArray(capacity)
    private val janky = BooleanArray(capacity)
    private var size = 0
    private var head = 0
    private val scratch = LongArray(capacity)

    fun add(vsyncNanos: Long, durationNanos: Long, isJanky: Boolean) {
        vsync[head] = vsyncNanos
        duration[head] = durationNanos
        janky[head] = isJanky
        head = (head + 1) % capacity
        if (size < capacity) size++
    }

    /** Frames whose vsync falls within one second before [nowNanos]. */
    fun fps(nowNanos: Long): Int {
        var count = 0
        for (i in 0 until size) {
            val age = nowNanos - vsync[i]
            if (age in 0..NANOS_PER_SECOND) count++
        }
        return count
    }

    fun p95Millis(): Float {
        if (size == 0) return 0f
        for (i in 0 until size) scratch[i] = duration[i]
        scratch.sort(0, size)
        val index = ((size - 1) * 0.95f).toInt()
        return scratch[index] / 1_000_000f
    }

    fun jankRatio(): Float {
        if (size == 0) return 0f
        var count = 0
        for (i in 0 until size) if (janky[i]) count++
        return count.toFloat() / size
    }

    fun clear() {
        size = 0
        head = 0
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
