package app.lucent.launcher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/**
 * Where the widgets of a page are on that page, in pixels from its top-left corner: the band
 * is [WidgetBand.COLUMNS] columns wide and [rows] rows high, each place inset by [gap].
 */
class BandGeometry(val left: Float, val width: Float, val height: Float, val rows: Int, val gap: Float) {
    private val column: Float = width / WidgetBand.COLUMNS
    private val row: Float = if (rows > 0) height / rows else 0f

    /** The pane of [slot], inside its gap. */
    fun rect(slot: WidgetSlot): Rect = Rect(
        Offset(left + slot.column * column + gap, slot.row * row + gap),
        Size(slot.columns * column - 2 * gap, slot.rows * row - 2 * gap),
    )

    /** How many columns into the band [x] is. */
    fun columnsAt(x: Float): Float = (x - left) / column

    /** How many rows down the band [y] is; past everything when the band is empty. */
    fun rowsAt(y: Float): Float = if (row > 0f) y / row else Float.MAX_VALUE

    /**
     * The place under [point], to be picked up by: none in the corners that hold the marks to
     * remove, stack and resize, each [marks] wide, which keep their own touches.
     */
    fun slotAt(slots: List<WidgetSlot>, point: Offset, marks: Float): WidgetSlot? {
        val slot = slots.firstOrNull { rect(it).contains(point) } ?: return null
        val pane = rect(slot)
        val top = point.y < pane.top + marks
        val bottom = point.y > pane.bottom - marks
        val start = point.x < pane.left + marks
        val end = point.x > pane.right - marks
        return if ((top && (start || end)) || (bottom && end)) null else slot
    }

    companion object {
        /** The band of a page of [grid] holding [widgets]: its panes line up with the icons' outer edges. */
        fun of(grid: GridGeometry, widgets: List<HomeWidget>, gap: Float): BandGeometry {
            val edge = grid.sidePadding + (grid.cellWidth - grid.iconSize) / 2f
            val left = (edge - gap).coerceAtLeast(0f)
            return BandGeometry(
                left = left,
                width = grid.width - 2 * left,
                height = WidgetBand.rows(widgets, grid.rows) * grid.cellHeight,
                rows = WidgetBand.lines(widgets).sumOf { it.rows },
                gap = gap,
            )
        }
    }
}
