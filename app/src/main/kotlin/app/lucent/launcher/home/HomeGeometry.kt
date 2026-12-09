package app.lucent.launcher.home

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where the cells of a page are. Offsets are in the coordinates of the home screen's root,
 * for the page currently in view; everything is in pixels.
 *
 * @param height of the rows of icons.
 * @param contentHeight height of an icon with its caption, centred in each cell.
 * @param inset how far below the top of the page the rows of icons start: the height of the
 *   page's widgets.
 */
class GridGeometry(
    val top: Float,
    val width: Float,
    val height: Float,
    val sidePadding: Float,
    val columns: Int,
    val rows: Int,
    val iconSize: Float,
    val contentHeight: Float,
    val inset: Float = 0f,
) {
    val cellWidth: Float = (width - 2 * sidePadding) / columns
    val cellHeight: Float = height / rows
    val capacity: Int = columns * rows

    /** Top of the icon inside its cell. */
    val iconTop: Float = (cellHeight - contentHeight) / 2f

    /** Top-left corner of a cell, relative to the page; on whole pixels so icons stay crisp. */
    fun cellOrigin(index: Int): Offset = Offset(
        (sidePadding + (index % columns) * cellWidth).roundToInt().toFloat(),
        (inset + (index / columns) * cellHeight).roundToInt().toFloat(),
    )

    /** The same grid with its first [bandRows] rows given over to widgets. */
    fun below(bandRows: Int): GridGeometry {
        val taken = bandRows.coerceIn(0, rows - 1)
        if (taken == 0) return this
        return GridGeometry(
            top = top,
            width = width,
            height = height - taken * cellHeight,
            sidePadding = sidePadding,
            columns = columns,
            rows = rows - taken,
            iconSize = iconSize,
            contentHeight = contentHeight,
            inset = inset + taken * cellHeight,
        )
    }

    fun iconCenter(index: Int): Offset {
        val origin = cellOrigin(index)
        return Offset(origin.x + cellWidth / 2f, top + origin.y + iconTop + iconSize / 2f)
    }

    /** The cell under [position], or null above or below the grid. Columns extend to the edges. */
    fun cellAt(position: Offset): Int? {
        val y = position.y - top - inset
        if (y < 0f || y >= height) return null
        val column = ((position.x - sidePadding) / cellWidth).toInt().coerceIn(0, columns - 1)
        val row = (y / cellHeight).toInt().coerceIn(0, rows - 1)
        return row * columns + column
    }

    /** The cell whose icon or caption is under [position]; the gaps between icons are nobody's. */
    fun iconAt(position: Offset, slack: Float): Int? {
        val index = cellAt(position) ?: return null
        val center = iconCenter(index)
        val half = iconSize / 2f + slack
        val below = contentHeight - iconSize / 2f + slack
        val dy = position.y - center.y
        return index.takeIf { abs(position.x - center.x) <= half && dy >= -half && dy <= below }
    }
}

/** The dock: up to [DOCK_CAPACITY] icons spread evenly along a bar. Pixels, root coordinates. */
class DockGeometry(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val sidePadding: Float,
    val iconSize: Float,
) {
    /** Centre of icon [index] when the dock holds [count] icons. */
    fun slotCenter(index: Int, count: Int): Offset {
        val inner = width - 2 * sidePadding
        val gap = (inner - count * iconSize) / (count + 1)
        return Offset(left + sidePadding + gap * (index + 1) + iconSize * (index + 0.5f), top + height / 2f)
    }

    fun contains(position: Offset, slack: Float = 0f): Boolean = position.x >= left &&
        position.x <= left + width &&
        position.y >= top - slack &&
        position.y <= top + height + slack

    /** Which of [count] equal shares of the bar [x] falls in. */
    fun slotAt(x: Float, count: Int): Int =
        ((x - left) / (width / count.coerceAtLeast(1))).toInt().coerceIn(0, (count - 1).coerceAtLeast(0))

    fun iconAt(position: Offset, count: Int, slack: Float): Int? {
        if (count == 0 || !contains(position)) return null
        return (0 until count).firstOrNull { abs(position.x - slotCenter(it, count).x) <= iconSize / 2f + slack }
    }
}

/** What a dragged item is over. */
sealed interface Hit {
    /** @param inner over the middle of the cell: on an occupied cell that means "into", not "before". */
    data class Cell(val page: Int, val index: Int, val inner: Boolean) : Hit

    data class DockSlot(val index: Int) : Hit

    /** Held against a side of the screen: -1 for the previous page, 1 for the next. */
    data class Edge(val direction: Int) : Hit

    data object None : Hit
}

/**
 * Reads a drag position against the screen.
 *
 * @param edgeWidth how close to a side of the screen counts as asking for the next page.
 * @param innerRadius how close to an icon's centre counts as dropping into it.
 */
class HomeGeometry(val grid: GridGeometry, val dock: DockGeometry, val edgeWidth: Float, val innerRadius: Float) {
    /** The same screen for a page whose first [bandRows] rows hold widgets. */
    fun below(bandRows: Int): HomeGeometry =
        if (bandRows <= 0) this else HomeGeometry(grid.below(bandRows), dock, edgeWidth, innerRadius)

    /**
     * @param center centre of the dragged item.
     * @param page the page in view.
     * @param dockSlots how many icons the dock would hold with the dragged item in it.
     */
    fun hit(center: Offset, page: Int, dockSlots: Int): Hit {
        if (dock.contains(center, slack = dock.iconSize / 4f)) {
            return if (dockSlots <= DOCK_CAPACITY) Hit.DockSlot(dock.slotAt(center.x, dockSlots)) else Hit.None
        }
        if (center.x < edgeWidth) return Hit.Edge(-1)
        if (center.x > grid.width - edgeWidth) return Hit.Edge(1)
        val cell = grid.cellAt(center) ?: return Hit.None
        return Hit.Cell(page, cell, inner = (center - grid.iconCenter(cell)).getDistance() <= innerRadius)
    }
}
