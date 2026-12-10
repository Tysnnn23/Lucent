package app.lucent.launcher.migration

import android.content.ComponentName
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.home.DOCK_CAPACITY
import app.lucent.launcher.home.FOLDER_CAPACITY
import app.lucent.launcher.home.HomeWidget
import app.lucent.launcher.home.StoredItem
import app.lucent.launcher.home.StoredLayout

/**
 * One thing on another launcher's home screen, as that launcher records it.
 *
 * @property container where it is: [DESKTOP], [DOCK], or the [id] of the folder that holds it.
 * @property screen the page it is on; for the dock, its place along it.
 */
data class ForeignItem(
    val id: Long,
    val kind: Kind,
    val container: Long,
    val screen: Int,
    val cellX: Int,
    val cellY: Int,
    val component: ComponentName? = null,
    val title: String? = null,
    val rank: Int = 0,
) {
    enum class Kind { App, Folder, Widget, Other }

    companion object {
        const val DESKTOP = -100L
        const val DOCK = -101L
    }
}

/** What came of asking the phone's other launcher for its home screen. */
sealed interface ForeignRead {
    /** @property launcher the name the other launcher goes by, for the user to recognise it. */
    data class Layout(val launcher: String, val items: List<ForeignItem>) : ForeignRead

    /** The other launcher is there and keeps its home screen to itself. */
    data class Refused(val launcher: String) : ForeignRead

    /** No launcher on this phone shares its home screen in a form known here. */
    data object Unavailable : ForeignRead
}

/**
 * Another launcher's home screen, laid out the way Lucent lays things out.
 *
 * @property widgetsLeft widgets that stay behind: a widget belongs to the launcher showing it.
 * @property unknownLeft things that were neither an installed app nor a folder of some.
 */
data class ImportedLayout(
    val launcher: String,
    val stored: StoredLayout,
    val apps: Int,
    val folders: Int,
    val widgetsLeft: Int,
    val unknownLeft: Int,
)

object ForeignLayout {
    /**
     * Turns the rows of another launcher into pages: the same apps on the same pages, in the
     * same reading order, in the same folders, and the same dock.
     *
     * Lucent fills a page row by row, so gaps left between icons close up. A folder holding
     * more than Lucent's do becomes several, side by side. What the other dock holds beyond
     * Lucent's four places moves to the end of the first page.
     *
     * @param apps the apps installed, first choice first where one app appears twice.
     * @param keep widgets of Lucent's own to leave where they are, with their page.
     */
    fun arrange(
        launcher: String,
        items: List<ForeignItem>,
        apps: List<AppEntry>,
        keep: List<Pair<Int, HomeWidget>> = emptyList(),
    ): ImportedLayout {
        val byComponent = HashMap<ComponentName, AppEntry>()
        for (app in apps) byComponent.putIfAbsent(app.component, app)
        val placed = HashSet<String>()
        var unknown = 0
        var folders = 0

        // A row that others name as their container is a folder, whatever it calls itself:
        // launchers have more kinds of folders than one.
        val containers = items.mapTo(HashSet()) { it.container }
        val members = items.filter { it.container >= 0 }.groupBy { it.container }

        fun key(item: ForeignItem): String? {
            val app = item.component?.let(byComponent::get)
            if (app == null) {
                unknown++
                return null
            }
            return app.key.takeIf(placed::add)
        }

        fun convert(item: ForeignItem): List<StoredItem> = when {
            item.kind == ForeignItem.Kind.Folder || item.id in containers -> {
                val keys = members[item.id].orEmpty()
                    .sortedWith(compareBy({ it.screen }, { it.rank }, { it.cellY }, { it.cellX }))
                    .filter { it.kind == ForeignItem.Kind.App }
                    .mapNotNull(::key)
                when {
                    keys.isEmpty() -> emptyList()

                    // A folder of one is no folder.
                    keys.size == 1 -> listOf(StoredItem.App(keys.single()))

                    else -> keys.chunked(FOLDER_CAPACITY).mapIndexed { index, chunk ->
                        folders++
                        val name = item.title?.takeIf { it.isNotBlank() }
                        StoredItem.Folder(
                            id = if (index == 0) "m${item.id}" else "m${item.id}-${index + 1}",
                            name = if (index == 0) name else name?.let { "$it ${index + 1}" },
                            keys = chunk,
                        )
                    }
                }
            }

            item.kind == ForeignItem.Kind.App -> listOfNotNull(key(item)?.let { StoredItem.App(it) })

            else -> emptyList()
        }

        val docked = items.filter { it.container == ForeignItem.DOCK }
            .sortedWith(compareBy({ it.screen }, { it.cellX }))
            .flatMap(::convert)
        val desktop = items.filter { it.container == ForeignItem.DESKTOP }
        val pages = desktop.map { it.screen }.distinct().sorted().map { screen ->
            desktop.filter { it.screen == screen }
                .sortedWith(compareBy({ it.cellY }, { it.cellX }))
                .flatMap(::convert)
        }.filter { it.isNotEmpty() }.toMutableList()

        val overflow = docked.drop(DOCK_CAPACITY)
        if (overflow.isNotEmpty()) {
            if (pages.isEmpty()) pages += overflow else pages[0] = pages[0] + overflow
        }
        if (pages.isEmpty()) pages += emptyList<StoredItem>()

        val stored = StoredLayout(
            dock = docked.take(DOCK_CAPACITY),
            pages = pages,
            widgets = keep.map { (page, widget) -> page.coerceAtMost(pages.lastIndex) to widget },
        )
        return ImportedLayout(
            launcher = launcher,
            stored = stored,
            apps = placed.size,
            folders = folders,
            widgetsLeft = desktop.count { it.kind == ForeignItem.Kind.Widget },
            unknownLeft = unknown,
        )
    }
}
