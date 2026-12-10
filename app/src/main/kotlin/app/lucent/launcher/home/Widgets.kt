package app.lucent.launcher.home

/** The sizes a widget comes in, measured in rows of the grid. */
enum class WidgetSize(val rows: Int, val halfWidth: Boolean) {
    /** Half the width of the page, two rows: two of them sit side by side. */
    Small(2, true),

    /** The width of the page, two rows. */
    Medium(2, false),

    /** The width of the page, four rows. */
    Large(4, false),

    /** The width of the page, six rows: most of a page. */
    ExtraLarge(6, false),
    ;

    companion object {
        /**
         * The size a widget asking for at least [minWidthDp] by [minHeightDp] is given, on a
         * page [pageWidthDp] wide with rows [rowHeightDp] high: the smallest it fits in.
         */
        fun fitting(minWidthDp: Int, minHeightDp: Int, pageWidthDp: Float, rowHeightDp: Float): WidgetSize {
            val rows = if (rowHeightDp <= 0f) 2f else minHeightDp / rowHeightDp
            return when {
                rows > Large.rows -> ExtraLarge
                rows > Medium.rows -> Large
                minWidthDp > pageWidthDp / 2f -> Medium
                else -> Small
            }
        }
    }
}

/** The widgets Lucent draws itself. */
enum class WidgetKind(val answersTaps: Boolean = false) {
    Clock,

    /** A tap asks for leave to show the user's events, then opens their calendar. */
    Calendar(answersTaps = true),
    Battery,

    /** A tap asks for the weather again, or for a town when none is chosen. */
    Weather(answersTaps = true),

    /** Another app's widget, drawn by the system; its touches are its own. */
    App,
}

/**
 * A widget on the home screen.
 *
 * @param appWidgetId for another app's widget, the number the system knows it by; 0 otherwise.
 * @param provider for another app's widget, which widget of which app it is.
 * @param stack the stack it belongs to: widgets next to each other with the same stack share
 *   one place on the page and are leafed through. Empty for a widget on its own.
 */
data class HomeWidget(
    val id: String,
    val kind: WidgetKind,
    val size: WidgetSize,
    val appWidgetId: Int = 0,
    val provider: String = "",
    val stack: String = "",
) {
    val key: String get() = "widget:$id"
}

/** How many cells a page has, and in what shape. */
data class PageShape(val columns: Int, val rows: Int) {
    val cells: Int get() = columns * rows

    companion object {
        /** A page of [count] cells whose shape does not matter, because nothing spans rows on it. */
        fun cells(count: Int) = PageShape(count.coerceAtLeast(1), 1)
    }
}

/**
 * One place of a band: where the widget in front of it stands, in columns from the band's left
 * and rows from its top.
 */
data class WidgetSlot(val front: HomeWidget, val column: Int, val columns: Int, val row: Int, val rows: Int)

/** One line of a page's widgets: one wide widget, or up to two small ones side by side. */
data class WidgetLine(val widgets: List<HomeWidget>, val rows: Int)

/**
 * The widgets of a page stand at its top, above the icons, in lines: a wide widget has a line
 * to itself, small ones pair up. Pure arithmetic on rows; the screen turns rows into pixels.
 */
object WidgetBand {
    /** The band is this many columns wide: a small widget takes one, any other all of them. */
    const val COLUMNS = 2

    /** Every place of the band, in order, with where it stands. */
    fun slots(widgets: List<HomeWidget>): List<WidgetSlot> {
        var row = 0
        return lines(widgets).flatMap { line ->
            val placed = line.widgets.mapIndexed { index, widget ->
                val half = widget.size.halfWidth
                WidgetSlot(
                    widget,
                    column = if (half) index else 0,
                    columns = if (half) 1 else COLUMNS,
                    row = row,
                    rows = line.rows,
                )
            }
            row += line.rows
            placed
        }
    }

    /**
     * Before which of [slots] something held at [x] columns and [y] rows would go, reading the
     * band like a page: before the first place that is further down, or on the same line and
     * centred further right. Their number when it goes after them all.
     */
    fun insertionIndex(slots: List<WidgetSlot>, x: Float, y: Float): Int {
        slots.forEachIndexed { index, slot ->
            val below = y < slot.row
            val sameLine = y < slot.row + slot.rows
            if (below || (sameLine && x < slot.column + slot.columns / 2f)) return index
        }
        return slots.size
    }

    /** How many widgets one stack holds at most. */
    const val MAX_STACK = 6

    /** The widget on top of each place: every lone widget, and the first of every stack. */
    fun fronts(widgets: List<HomeWidget>): List<HomeWidget> = widgets.filterIndexed { index, widget ->
        widget.stack.isEmpty() || index == 0 || widgets[index - 1].stack != widget.stack
    }

    /** Everything that shares [member]'s place, in order: itself alone, or its whole stack. */
    fun stackOf(widgets: List<HomeWidget>, member: HomeWidget): List<HomeWidget> {
        val at = widgets.indexOf(member)
        if (at < 0 || member.stack.isEmpty()) return listOf(member)
        var from = at
        while (from > 0 && widgets[from - 1].stack == member.stack) from--
        var to = at
        while (to < widgets.lastIndex && widgets[to + 1].stack == member.stack) to++
        return widgets.subList(from, to + 1)
    }

    /** Lays [widgets] out in lines, in order; a stack takes the place of one widget. */
    fun lines(widgets: List<HomeWidget>): List<WidgetLine> {
        val lines = ArrayList<WidgetLine>()
        var pending: HomeWidget? = null
        for (widget in fronts(widgets)) {
            if (!widget.size.halfWidth) {
                // A small widget waiting for a partner keeps its line; the wide one follows it.
                pending?.let { lines += WidgetLine(listOf(it), it.size.rows) }
                pending = null
                lines += WidgetLine(listOf(widget), widget.size.rows)
            } else if (pending == null) {
                pending = widget
            } else {
                lines += WidgetLine(listOf(pending, widget), widget.size.rows)
                pending = null
            }
        }
        pending?.let { lines += WidgetLine(listOf(it), it.size.rows) }
        return lines
    }

    /** Rows [widgets] ask for. */
    fun wantedRows(widgets: List<HomeWidget>): Int = lines(widgets).sumOf { it.rows }

    /**
     * Rows [widgets] take on a page of [pageRows] rows: what they ask for, but always leaving
     * one row of icons. When they ask for more (the grid was made coarser since), they are
     * drawn squeezed into what there is rather than dropped.
     */
    fun rows(widgets: List<HomeWidget>, pageRows: Int): Int =
        wantedRows(widgets).coerceAtMost((pageRows - 1).coerceAtLeast(0))

    /**
     * The size a new widget that would like to be [wanted] gets on a page already holding
     * [widgets]: that size if there is room, else the largest smaller one of the same width
     * or wider that fits; null when not even that does.
     */
    fun sizeFor(widgets: List<HomeWidget>, wanted: WidgetSize, pageRows: Int): WidgetSize? {
        val smaller = when (wanted) {
            WidgetSize.ExtraLarge -> listOf(WidgetSize.Large, WidgetSize.Medium)
            WidgetSize.Large -> listOf(WidgetSize.Medium)
            WidgetSize.Medium, WidgetSize.Small -> emptyList()
        }
        return (listOf(wanted) + smaller).firstOrNull { size ->
            fits(widgets + HomeWidget("?", WidgetKind.Clock, size), pageRows)
        }
    }

    /** Whether [widgets] fit a page of [pageRows] rows without being squeezed. */
    fun fits(widgets: List<HomeWidget>, pageRows: Int): Boolean = wantedRows(widgets) <= pageRows - 1
}
