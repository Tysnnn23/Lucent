package app.lucent.launcher.home

import app.lucent.launcher.apps.AppEntry

/** A layout as it is kept on disk: app keys instead of apps, which may have gone since. */
data class StoredLayout(
    val dock: List<StoredItem>,
    val pages: List<List<StoredItem>>,
    /** Keys of the apps taken off the home screen, in a fixed order so that equal layouts compare equal. */
    val hidden: List<String> = emptyList(),
    /** Widgets with the number of the page they are on, in page order. */
    val widgets: List<Pair<Int, HomeWidget>> = emptyList(),
)

sealed interface StoredItem {
    data class App(val key: String) : StoredItem

    data class Folder(val id: String, val name: String?, val keys: List<String>) : StoredItem
}

fun HomeLayout.toStored(): StoredLayout {
    fun HomeItem.stored(): StoredItem = when (this) {
        is HomeItem.App -> StoredItem.App(key)
        is HomeItem.Folder -> StoredItem.Folder(id, name, apps.map { it.key })
    }
    val widgets = bands.toSortedMap().flatMap { (page, band) -> band.map { page to it } }
    return StoredLayout(
        dock.map {
            it.stored()
        },
        pages.map { page -> page.map { it.stored() } },
        hidden.sorted(),
        widgets,
    )
}

/**
 * Rebuilds a stored layout against the apps installed now: apps that went away leave, a
 * folder that lost everything leaves, and apps never seen before join the end of the last
 * page. Every installed app ends up on the home screen exactly once, except those the user
 * took off it, which stay off.
 */
fun reconcile(stored: StoredLayout, apps: List<AppEntry>): HomeLayout {
    val byKey = apps.associateBy { it.key }
    val placed = HashSet<String>()

    fun app(key: String): AppEntry? = byKey[key]?.takeIf { placed.add(key) }

    fun StoredItem.live(): HomeItem? = when (this) {
        is StoredItem.App -> app(key)?.let { HomeItem.App(it) }

        is StoredItem.Folder -> {
            // Apps beyond what a folder holds are not claimed: they come back as new apps below.
            val members = ArrayList<AppEntry>()
            for (key in keys) {
                if (members.size == FOLDER_CAPACITY) break
                app(key)?.let(members::add)
            }
            members.takeIf { it.isNotEmpty() }?.let { HomeItem.Folder(id, it, name) }
        }
    }

    val dock = stored.dock.mapNotNull { it.live() }
    val pages = stored.pages.map { page -> page.mapNotNull { it.live() } }.toMutableList()
    val overflow = dock.drop(DOCK_CAPACITY)
    // Hidden apps that are gone are forgotten: reinstalled, they come back like any new app.
    val hidden = stored.hidden.filterTo(LinkedHashSet()) { it in byKey && it !in placed }
    val fresh = overflow + apps.filterNot { it.key in placed || it.key in hidden }.map { HomeItem.App(it) }
    if (pages.isEmpty()) pages += emptyList<HomeItem>()
    if (fresh.isNotEmpty()) pages[pages.lastIndex] = pages.last() + fresh
    // Widgets keep their page; one stored for a page that no longer exists joins the last.
    val bands = stored.widgets.groupBy({ it.first.coerceIn(0, pages.lastIndex) }, { it.second })
    return HomeLayout(dock.take(DOCK_CAPACITY), pages, hidden, bands).withoutEmptyPages()
}

/**
 * A line-based text form: one record per line, fields separated by tabs. Plain enough to
 * read in a bug report and to keep readable across versions.
 */
object LayoutCodec {
    private const val HEADER = "lucent-layout\t1"

    fun encode(layout: StoredLayout): String = buildString {
        fun item(item: StoredItem) {
            when (item) {
                is StoredItem.App -> appendLine("app\t${item.key}")

                is StoredItem.Folder -> {
                    appendLine("folder\t${item.id}\t${escape(item.name.orEmpty())}")
                    item.keys.forEach { appendLine("in\t$it") }
                }
            }
        }
        appendLine(HEADER)
        appendLine("dock")
        layout.dock.forEach(::item)
        layout.pages.forEach { page ->
            appendLine("page")
            page.forEach(::item)
        }
        layout.hidden.forEach { appendLine("hidden\t$it") }
        layout.widgets.forEach { (page, widget) ->
            val own = "widget\t$page\t${widget.id}\t${widget.kind.name}\t${widget.size.name}"
            if (widget.kind != WidgetKind.App && widget.stack.isEmpty()) {
                appendLine(own)
            } else {
                // The longer form: the system's number, the provider ("-" for none), the stack.
                appendLine("$own\t${widget.appWidgetId}\t${widget.provider.ifEmpty { "-" }}\t${widget.stack}")
            }
        }
    }

    /** Null when [text] is not a layout this version understands. */
    fun decode(text: String): StoredLayout? {
        val lines = text.lineSequence().filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != HEADER) return null
        val dock = ArrayList<StoredItem>()
        val pages = ArrayList<MutableList<StoredItem>>()
        val hidden = ArrayList<String>()
        val widgets = ArrayList<Pair<Int, HomeWidget>>()
        var section: MutableList<StoredItem>? = null
        for (line in lines.drop(1)) {
            val fields = line.split('\t')
            when (fields[0]) {
                "dock" -> section = dock

                "page" -> section = ArrayList<StoredItem>().also { pages += it }

                "app" -> section?.add(StoredItem.App(fields.getOrNull(1) ?: return null))

                "folder" -> {
                    val id = fields.getOrNull(1) ?: return null
                    val name = unescape(fields.getOrNull(2).orEmpty()).ifEmpty { null }
                    section?.add(StoredItem.Folder(id, name, emptyList()))
                }

                "in" -> {
                    val key = fields.getOrNull(1) ?: return null
                    val items = section ?: return null
                    val folder = items.lastOrNull() as? StoredItem.Folder ?: return null
                    items[items.lastIndex] = folder.copy(keys = folder.keys + key)
                }

                "hidden" -> hidden += fields.getOrNull(1) ?: return null

                // A widget of a kind or size this version does not know is left out, not fatal.
                "widget" -> widget(fields)?.let(widgets::add)

                // A record from a newer version: skipped rather than losing the whole layout.
                else -> Unit
            }
        }
        return StoredLayout(dock, pages, hidden, widgets)
    }

    private fun widget(fields: List<String>): Pair<Int, HomeWidget>? {
        val page = fields.getOrNull(1)?.toIntOrNull() ?: return null
        val id = fields.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: return null
        val kind = WidgetKind.entries.firstOrNull { it.name == fields.getOrNull(3) } ?: return null
        val size = WidgetSize.entries.firstOrNull { it.name == fields.getOrNull(4) } ?: return null
        val stack = fields.getOrNull(7).orEmpty()
        if (kind != WidgetKind.App) return page to HomeWidget(id, kind, size, stack = stack)
        // Another app's widget is nothing without the number the system knows it by.
        val appWidgetId = fields.getOrNull(5)?.toIntOrNull() ?: return null
        val provider = fields.getOrNull(6)?.takeIf { it.isNotEmpty() && it != "-" } ?: return null
        return page to HomeWidget(id, kind, size, appWidgetId, provider, stack)
    }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unescape(text: String): String = buildString {
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '\\' && index + 1 < text.length) {
                index++
                append(
                    when (text[index]) {
                        't' -> '\t'
                        'n' -> '\n'
                        else -> text[index]
                    },
                )
            } else {
                append(char)
            }
            index++
        }
    }
}
