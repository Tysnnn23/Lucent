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
    Calendar,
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
 */
data class HomeWidget(
    val id: String,
    val kind: WidgetKind,
    val size: WidgetSize,
    val appWidgetId: Int = 0,
    val provider: String = "",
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

/** One line of a page's widgets: one wide widget, or up to two small ones side by side. */
data class WidgetLine(val widgets: List<HomeWidget>, val rows: Int)

/**
 * The widgets of a page stand at its top, above the icons, in lines: a wide widget has a line
 * to itself, small ones pair up. Pure arithmetic on rows; the screen turns rows into pixels.
 */
object WidgetBand {
    /** Lays [widgets] out in lines, in order. */
    fun lines(widgets: List<HomeWidget>): List<WidgetLine> {
        val lines = ArrayList<WidgetLine>()
        var pending: HomeWidget? = null
        for (widget in widgets) {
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
