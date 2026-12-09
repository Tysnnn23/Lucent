package app.lucent.launcher.glass

/**
 * Picks the glass tier from measured frames.
 *
 * Feed it every rendered frame. It watches the share of frames that missed their deadline over
 * a sliding window:
 *  - too many misses → step down one tier;
 *  - a long clean run → try one tier up again;
 *  - if a tier fails shortly after being tried, it is ruled out for the rest of the session so
 *    the picture never oscillates between two looks.
 *
 * Pure logic, no Android types: the frame source is injected by [FrameMonitor].
 */
class QualityGovernor(
    initial: GlassQuality = GlassQuality.Full,
    private val windowSize: Int = 90,
    private val settleFrames: Int = 45,
    private val downgradeJankRatio: Float = 0.2f,
    private val cleanJankRatio: Float = 0.04f,
    private val upgradeAfterCleanFrames: Int = 1800,
    private val probationFrames: Int = 600,
) {
    var quality: GlassQuality = initial
        private set

    /** Best tier still allowed; lowered when a tier proves too heavy for this device. */
    var ceiling: GlassQuality = GlassQuality.Full
        private set

    private val window = BooleanArray(windowSize)
    private var filled = 0
    private var cursor = 0
    private var jankInWindow = 0
    private var skip = 0
    private var cleanRun = 0
    private var framesSinceUpgrade = Int.MAX_VALUE

    /** Share of janky frames in the current window, 0 when the window is not full yet. */
    val jankRatio: Float
        get() = if (filled < windowSize) 0f else jankInWindow.toFloat() / windowSize

    /** @return the tier to render the next frame with. */
    fun onFrame(janky: Boolean): GlassQuality {
        if (skip > 0) {
            // Frames right after a tier change carry shader compilation and layer rebuilds.
            skip--
            return quality
        }
        push(janky)
        if (framesSinceUpgrade != Int.MAX_VALUE && ++framesSinceUpgrade >= probationFrames) {
            // The tier survived its probation.
            framesSinceUpgrade = Int.MAX_VALUE
        }
        if (filled < windowSize) return quality

        val ratio = jankRatio
        when {
            ratio >= downgradeJankRatio && quality != GlassQuality.Static -> {
                if (framesSinceUpgrade < probationFrames) {
                    // The tier we just tried cannot hold: never offer it again this session.
                    ceiling = quality.lower()
                }
                switchTo(quality.lower())
            }

            ratio <= cleanJankRatio -> {
                cleanRun++
                if (cleanRun >= upgradeAfterCleanFrames && quality.ordinal > ceiling.ordinal) {
                    switchTo(quality.higher())
                    framesSinceUpgrade = 0
                }
            }

            else -> cleanRun = 0
        }
        return quality
    }

    /** Forget history, e.g. when the screen turns back on or the user changes the wallpaper. */
    fun reset(to: GlassQuality = quality) {
        quality = to
        clearWindow()
        cleanRun = 0
        framesSinceUpgrade = Int.MAX_VALUE
    }

    private fun switchTo(next: GlassQuality) {
        if (next == quality) return
        quality = next
        clearWindow()
        cleanRun = 0
        skip = settleFrames
        framesSinceUpgrade = Int.MAX_VALUE
    }

    private fun push(janky: Boolean) {
        if (filled == windowSize) {
            if (window[cursor]) jankInWindow--
        } else {
            filled++
        }
        window[cursor] = janky
        if (janky) jankInWindow++
        cursor = (cursor + 1) % windowSize
    }

    private fun clearWindow() {
        window.fill(false)
        filled = 0
        cursor = 0
        jankInWindow = 0
    }
}
