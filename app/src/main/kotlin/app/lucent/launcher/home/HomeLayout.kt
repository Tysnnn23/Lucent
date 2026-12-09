package app.lucent.launcher.home

import app.lucent.launcher.apps.AppEntry

/** One cell of the home screen. */
sealed interface HomeItem {
    /** Stable identity, used to keep icons' state when the layout changes. */
    val key: String

    data class App(val entry: AppEntry) : HomeItem {
        override val key: String get() = entry.key
    }

    data class Folder(val id: String, val apps: List<AppEntry>) : HomeItem {
        override val key: String get() = "folder:$id"
    }
}

/**
 * Everything on the home screen: the dock, then one ordered run of items that flows across
 * as many pages as it needs. Order, not coordinates, is the source of truth, so the same
 * layout fits any screen height.
 */
data class HomeLayout(val dock: List<AppEntry> = emptyList(), val items: List<HomeItem> = emptyList()) {
    /** Every app reachable from the home screen, each exactly once. */
    val apps: List<AppEntry>
        get() = dock + items.flatMap { item ->
            when (item) {
                is HomeItem.App -> listOf(item.entry)
                is HomeItem.Folder -> item.apps
            }
        }
}

const val HOME_COLUMNS = 4
const val FOLDER_CAPACITY = 9

/**
 * First-run arrangement: the dock, then every other app in the order given (alphabetical).
 * Until folders can be made by hand, one is seeded with the tail of the list so that pages
 * stay a contiguous alphabetical run.
 *
 * @param folderIndex cell of the first page that holds the folder.
 */
fun defaultHomeLayout(
    apps: List<AppEntry>,
    dock: List<AppEntry>,
    folderIndex: Int = 5,
    folderSize: Int = FOLDER_CAPACITY,
): HomeLayout {
    val dockKeys = dock.mapTo(HashSet()) { it.key }
    val remaining = apps.filterNot { it.key in dockKeys }
    // A folder only earns its place when the first page is still full without its apps.
    val seedFolder = folderSize > 1 && remaining.size >= folderIndex + folderSize + 1
    if (!seedFolder) return HomeLayout(dock, remaining.map { HomeItem.App(it) })

    val loose = remaining.dropLast(folderSize)
    val folder = HomeItem.Folder(id = "default", apps = remaining.takeLast(folderSize))
    val items = buildList<HomeItem> {
        loose.forEach { add(HomeItem.App(it)) }
        add(folderIndex.coerceIn(0, size), folder)
    }
    return HomeLayout(dock, items)
}

/** Splits [items] into pages of [columns] x [rows] cells. There is always at least one page. */
fun paginate(items: List<HomeItem>, columns: Int, rows: Int): List<List<HomeItem>> {
    require(columns > 0 && rows > 0) { "a page needs at least one cell" }
    return items.chunked(columns * rows).ifEmpty { listOf(emptyList()) }
}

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
