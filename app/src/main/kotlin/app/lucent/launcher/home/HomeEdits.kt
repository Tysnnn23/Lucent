package app.lucent.launcher.home

import app.lucent.launcher.apps.AppEntry

/** A place an item can be put. */
sealed interface Slot {
    /** [page] may be one past the last page: the item then starts a new page. */
    data class Page(val page: Int, val index: Int) : Slot

    data class Dock(val index: Int) : Slot
}

/** The item with [key], or the app with that key if it sits inside a folder. */
fun HomeLayout.find(key: String): HomeItem? {
    for (item in dock + items) {
        if (item.key == key) return item
        if (item is HomeItem.Folder) item.apps.firstOrNull { it.key == key }?.let { return HomeItem.App(it) }
    }
    return null
}

/**
 * The layout without [key], which may name an item or an app inside a folder. A folder that
 * loses its last app goes with it. Pages keep their place even when emptied, so that page
 * numbers stay valid during a drag; see [withoutEmptyPages].
 */
fun HomeLayout.remove(key: String): HomeLayout {
    fun List<HomeItem>.without(): List<HomeItem> = mapNotNull { item ->
        when {
            item.key == key -> null

            item is HomeItem.Folder && item.apps.any { it.key == key } ->
                item.copy(apps = item.apps.filterNot { it.key == key }).takeIf { it.apps.isNotEmpty() }

            else -> item
        }
    }
    return copy(dock = dock.without(), pages = pages.map { it.without() })
}

/**
 * Puts [item] at [slot], or returns null when it cannot go there (a full dock). A page that
 * ends up over [capacity] hands its last item to the next one.
 */
fun HomeLayout.insert(item: HomeItem, slot: Slot, capacity: Int): HomeLayout? = when (slot) {
    is Slot.Dock -> {
        if (dock.size >= DOCK_CAPACITY) {
            null
        } else {
            copy(dock = dock.toMutableList().apply { add(slot.index.coerceIn(0, size), item) })
        }
    }

    is Slot.Page -> {
        val target = slot.page.coerceIn(0, pages.size)
        val grown = if (target == pages.size) pages + listOf(emptyList()) else pages
        val edited = grown.mapIndexed { index, page ->
            if (index == target) page.toMutableList().apply { add(slot.index.coerceIn(0, size), item) } else page
        }
        copy(pages = fitPages(edited, capacity))
    }
}

/** Takes the item (or folder member) [key] from wherever it is and puts it at [slot]. */
fun HomeLayout.move(key: String, slot: Slot, capacity: Int): HomeLayout? {
    val item = find(key) ?: return null
    return remove(key).insert(item, slot, capacity)
}

/** Whether dropping [item] onto [onto] makes or feeds a folder. */
fun canMerge(item: HomeItem, onto: HomeItem): Boolean = item is HomeItem.App &&
    item.key != onto.key &&
    when (onto) {
        is HomeItem.App -> true
        is HomeItem.Folder -> onto.apps.size < FOLDER_CAPACITY && onto.apps.none { it.key == item.key }
    }

/**
 * Drops the app [appKey] onto the item [ontoKey]: two apps become a folder where the second
 * one was, an app dropped on a folder joins it. Null when that is not possible.
 *
 * @param newFolderId identity given to a folder created here.
 */
fun HomeLayout.merge(appKey: String, ontoKey: String, newFolderId: String): HomeLayout? {
    val app = find(appKey) as? HomeItem.App ?: return null
    val without = remove(appKey)
    val onto = without.find(ontoKey) ?: return null
    if (!canMerge(app, onto)) return null
    val merged: HomeItem = when (onto) {
        is HomeItem.App -> HomeItem.Folder(newFolderId, listOf(onto.entry, app.entry))
        is HomeItem.Folder -> onto.copy(apps = onto.apps + app.entry)
    }

    fun List<HomeItem>.swap(): List<HomeItem> = map { if (it.key == ontoKey) merged else it }
    return without.copy(dock = without.dock.swap(), pages = without.pages.map { it.swap() })
}

/** Renames a folder; a blank name returns it to the default one. */
fun HomeLayout.renameFolder(id: String, name: String): HomeLayout {
    val clean = name.trim().take(MAX_FOLDER_NAME).ifEmpty { null }

    fun List<HomeItem>.renamed(): List<HomeItem> = map { item ->
        if (item is HomeItem.Folder && item.id == id) item.copy(name = clean) else item
    }
    return copy(dock = dock.renamed(), pages = pages.map { it.renamed() })
}

/** Whether the app [key] has a place on the home screen (the dock, a page or a folder). */
fun HomeLayout.holds(key: String): Boolean = (dock + items).any { item -> item.apps().any { it.key == key } }

/**
 * Takes the app [key] off the home screen without uninstalling it: it leaves its page, dock
 * or folder and is remembered as hidden, so that it is not dealt back onto a page.
 */
fun HomeLayout.hide(key: String): HomeLayout {
    if (!holds(key)) return this
    val without = remove(key)
    return without.copy(hidden = without.hidden + key)
}

/** Puts [app] back on the home screen, at the end of the last page. */
fun HomeLayout.show(app: AppEntry, capacity: Int): HomeLayout {
    if (holds(app.key)) return this
    val placed = insert(HomeItem.App(app), Slot.Page(pages.lastIndex, pages.last().size), capacity) ?: return this
    return placed.copy(hidden = placed.hidden - app.key)
}

/** Drops pages left with nothing on them; one page always remains. */
fun HomeLayout.withoutEmptyPages(): HomeLayout {
    val kept = pages.filter { it.isNotEmpty() }.ifEmpty { listOf(emptyList()) }
    return if (kept.size == pages.size) this else copy(pages = kept)
}

private const val MAX_FOLDER_NAME = 40

/**
 * Undo and redo for one editing session. Holds whole values: a layout is a few hundred
 * references, and nothing here needs to know what kind of change was made.
 */
class History<T>(private val limit: Int = 50) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Call with the value being replaced, before a new change is applied. */
    fun record(previous: T) {
        past.addLast(previous)
        if (past.size > limit) past.removeFirst()
        future.clear()
    }

    /** Steps back from [current]; null when there is nothing to undo. */
    fun undo(current: T): T? {
        val previous = past.removeLastOrNull() ?: return null
        future.addLast(current)
        return previous
    }

    fun redo(current: T): T? {
        val next = future.removeLastOrNull() ?: return null
        past.addLast(current)
        return next
    }

    fun clear() {
        past.clear()
        future.clear()
    }
}
