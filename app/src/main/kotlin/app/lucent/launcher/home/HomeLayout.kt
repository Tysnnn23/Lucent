package app.lucent.launcher.home

import app.lucent.launcher.apps.AppEntry

/** One cell of the home screen. */
sealed interface HomeItem {
    /** Stable identity, used to keep icons' state when the layout changes. */
    val key: String

    data class App(val entry: AppEntry) : HomeItem {
        override val key: String get() = entry.key
    }

    /** @param name what the user called it; null until they do, then the default name shows. */
    data class Folder(val id: String, val apps: List<AppEntry>, val name: String? = null) : HomeItem {
        override val key: String get() = "folder:$id"
    }
}

/**
 * Everything on the home screen: the dock, then pages the user arranges independently. On a
 * page, order (not coordinates) is the source of truth: items fill the grid row by row.
 *
 * @property hidden keys of the apps the user took off the home screen. They are still
 * installed and still in the app library; they are simply not put back on a page.
 * @property bands the widgets of each page that has some, by page number. They stand at the
 * top of their page and the icons fill what is left below.
 */
data class HomeLayout(
    val dock: List<HomeItem> = emptyList(),
    val pages: List<List<HomeItem>> = listOf(emptyList()),
    val hidden: Set<String> = emptySet(),
    val bands: Map<Int, List<HomeWidget>> = emptyMap(),
) {
    /** The widgets at the top of [page], in order. */
    fun widgetsOn(page: Int): List<HomeWidget> = bands[page].orEmpty()

    /** How many icons [page] holds on a screen of [shape]: what its widgets leave. */
    fun capacityOf(page: Int, shape: PageShape): Int =
        ((shape.rows - WidgetBand.rows(widgetsOn(page), shape.rows)) * shape.columns).coerceAtLeast(1)

    /** Every item on the pages, in reading order. */
    val items: List<HomeItem> get() = pages.flatten()

    /** Every app reachable from the home screen, each exactly once. */
    val apps: List<AppEntry> get() = (dock + items).flatMap { it.apps() }
}

internal fun HomeItem.apps(): List<AppEntry> = when (this) {
    is HomeItem.App -> listOf(entry)
    is HomeItem.Folder -> apps
}

const val HOME_COLUMNS = 4
const val DOCK_CAPACITY = 4
const val FOLDER_CAPACITY = 9

/** First-run arrangement: the dock, then every other app in the order given (alphabetical). */
fun defaultHomeLayout(apps: List<AppEntry>, dock: List<AppEntry>): HomeLayout {
    val dockKeys = dock.mapTo(HashSet()) { it.key }
    val remaining = apps.filterNot { it.key in dockKeys }
    return HomeLayout(dock.take(DOCK_CAPACITY).map { HomeItem.App(it) }, listOf(remaining.map { HomeItem.App(it) }))
}

/**
 * Makes every page hold at most [capacity] items: what does not fit moves to the front of
 * the following page, which pushes its own overflow on in turn. There is always one page.
 */
fun fitPages(pages: List<List<HomeItem>>, capacity: Int): List<List<HomeItem>> {
    require(capacity > 0) { "a page needs at least one cell" }
    return fitPages(pages) { capacity }
}

/** As above, where pages do not all hold the same: [capacity] says how much each one does. */
fun fitPages(pages: List<List<HomeItem>>, capacity: (page: Int) -> Int): List<List<HomeItem>> {
    val result = ArrayList<List<HomeItem>>(pages.size)
    var carried = emptyList<HomeItem>()
    for (page in pages) {
        val room = capacity(result.size).coerceAtLeast(1)
        val all = carried + page
        result += all.take(room)
        carried = all.drop(room)
    }
    while (carried.isNotEmpty()) {
        val room = capacity(result.size).coerceAtLeast(1)
        result += carried.take(room)
        carried = carried.drop(room)
    }
    return result.ifEmpty { listOf(emptyList()) }
}

/** The same layout with no page holding more icons than its widgets leave room for. */
fun HomeLayout.fitted(shape: PageShape): HomeLayout {
    val fitted = fitPages(pages) { capacityOf(it, shape) }
    return if (fitted == pages) this else copy(pages = fitted)
}

/** The same layout with no page over [capacity] cells. */
fun HomeLayout.fitted(capacity: Int): HomeLayout = fitted(PageShape.cells(capacity))

/** How many icon rows fit in [availableDp], within sane bounds for a phone. */
fun rowsThatFit(availableDp: Float, rowPitchDp: Float, min: Int = 3, max: Int = 7): Int =
    (availableDp / rowPitchDp).toInt().coerceIn(min, max)

/**
 * Where a released page swipe should land.
 *
 * @param position current pager position in pages (fractional while dragging).
 * @param velocity pages per second, positive towards higher pages.
 * @param startPage page the gesture started from; a swipe never travels more than one page.
 */
fun settlePage(position: Float, velocity: Float, startPage: Int, pageCount: Int): Int {
    // Where the finger's momentum would carry the page a short moment from now.
    val projected = position + velocity * FLING_LOOKAHEAD_SECONDS
    val nearest = Math.round(projected)
    return nearest.coerceIn(startPage - 1, startPage + 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
}

private const val FLING_LOOKAHEAD_SECONDS = 0.16f
