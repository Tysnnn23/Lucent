package app.lucent.launcher.glass

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Measures real frame times of a window (UI thread + render thread, as reported by the
 * platform) and runs the [QualityGovernor] on them.
 *
 * Frame metrics arrive on a private thread; results are published through [report] at most a
 * few times per second so the meter itself does not generate a meaningful amount of frames.
 */
class FrameMonitor(private val window: Window) {
    private val stats = FrameStats()
    private val governor = QualityGovernor()
    private val mutableReport = MutableStateFlow(FrameReport())
    val report: StateFlow<FrameReport> = mutableReport.asStateFlow()

    /** Set from the UI thread whenever the user changes the quality setting. */
    @Volatile
    var mode: QualityMode = QualityMode.Auto

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastPublishNanos = 0L

    /** When the screen was last asked to come back, until its first frame has been seen. */
    @Volatile
    private var returnStartNanos = 0L

    @Volatile
    private var returnMillis = 0f

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val returnStart = returnStartNanos
        if (returnStart != 0L) {
            returnStartNanos = 0L
            returnMillis = returnDelayMillis(
                startNanos = returnStart,
                intendedVsyncNanos = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                totalNanos = metrics.getMetric(FrameMetrics.TOTAL_DURATION),
            )
        }
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
        val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val deadline = metrics.getMetric(FrameMetrics.DEADLINE)
        val vsync = metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP)
        val janky = deadline > 0 && total > deadline
        stats.add(vsync, total, janky)

        val fixed = mode.fixedQuality()
        val quality = fixed ?: governor.onFrame(janky)
        val now = System.nanoTime()
        if (quality != mutableReport.value.quality || now - lastPublishNanos > PUBLISH_INTERVAL_NANOS) {
            publish(now, quality)
        }
    }

    fun start() {
        if (thread != null) return
        val newThread = HandlerThread("lucent-frame-metrics").also { it.start() }
        val newHandler = Handler(newThread.looper)
        thread = newThread
        handler = newHandler
        window.addOnFrameMetricsAvailableListener(listener, newHandler)
    }

    /** The screen is being brought back: the next frame tells how long that took. */
    fun markReturn() {
        returnStartNanos = System.nanoTime()
    }

    fun stop() {
        val current = thread ?: return
        runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
        current.quitSafely()
        thread = null
        handler = null
    }

    /** Recomputes the report without a new frame, so the meter can fall back to "idle". */
    fun refresh() {
        handler?.post { publish(System.nanoTime(), mode.fixedQuality() ?: governor.quality) }
    }

    private fun publish(nowNanos: Long, quality: GlassQuality) {
        lastPublishNanos = nowNanos
        mutableReport.value = FrameReport(
            fps = stats.fps(nowNanos),
            p95Millis = stats.p95Millis(),
            jankRatio = stats.jankRatio(),
            refreshRate = window.decorView.display?.refreshRate?.toInt() ?: 0,
            quality = quality,
            returnMillis = returnMillis,
        )
    }

    private companion object {
        const val PUBLISH_INTERVAL_NANOS = 250_000_000L
    }
}
