package app.lucent.launcher.wallpaper

/**
 * The wallpaper drifts a little against the pages as they turn, which sets it further back
 * than the icons. Lengths are in dp.
 */
object Parallax {
    /** How far the wallpaper moves for one page. */
    const val STEP_DP = 12f

    /**
     * The furthest the wallpaper ever is from its centred place, either way; it is drawn this
     * much wider than the screen on each side.
     */
    const val MAX_DP = 22f

    /**
     * Horizontal offset of the wallpaper with the pager at [position] (in pages) around
     * [center], the middle of the pages: the wallpaper is centred on the middle page and moves
     * against the swipe. With many pages the step shrinks so that the first and the last page
     * are both within [MAX_DP]; past the ends it follows the finger's rubber band, to a point.
     */
    fun offsetDp(position: Float, center: Float): Float {
        val step = if (center * STEP_DP > MAX_DP - OVERSCROLL_DP) (MAX_DP - OVERSCROLL_DP) / center else STEP_DP
        return (-(position - center) * step).coerceIn(-MAX_DP, MAX_DP)
    }

    /** Room kept for the rubber band past the first and last page. */
    private const val OVERSCROLL_DP = 4f
}
