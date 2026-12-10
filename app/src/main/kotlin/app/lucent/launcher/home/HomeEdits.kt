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
 * ends up over what it holds hands its last item to the next one.
 */
fun HomeLayout.insert(item: HomeItem, slot: Slot, capacity: Int): HomeLayout? =
    insert(item, slot, PageShape.cells(capacity))

fun HomeLayout.insert(item: HomeItem, slot: Slot, shape: PageShape): HomeLayout? = when (slot) {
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
        copy(pages = edited).fitted(shape)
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

/**
 * The folder [id] with its apps in [order], given by key. Anything but the same apps in
 * another order changes nothing.
 */
fun HomeLayout.reorderFolder(id: String, order: List<String>): HomeLayout {
    fun List<HomeItem>.reordered(): List<HomeItem> = map { item ->
        if (item !is HomeItem.Folder || item.id != id) return@map item
        val byKey = item.apps.associateBy { it.key }
        if (order.size != byKey.size || order.toSet() != byKey.keys) return@map item
        item.copy(apps = order.map(byKey::getValue))
    }
    return copy(dock = dock.reordered(), pages = pages.map { it.reordered() })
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
fun HomeLayout.show(app: AppEntry, capacity: Int): HomeLayout = show(app, PageShape.cells(capacity))

fun HomeLayout.show(app: AppEntry, shape: PageShape): HomeLayout {
    if (holds(app.key)) return this
    val placed = insert(HomeItem.App(app), Slot.Page(pages.lastIndex, pages.last().size), shape) ?: return this
    return placed.copy(hidden = placed.hidden - app.key)
}

/** Drops pages left with neither icons nor widgets on them; one page always remains. */
fun HomeLayout.withoutEmptyPages(): HomeLayout {
    val kept = pages.indices.filter { pages[it].isNotEmpty() || widgetsOn(it).isNotEmpty() }
    if (kept.size == pages.size) return this
    if (kept.isEmpty()) return copy(pages = listOf(emptyList()), bands = emptyMap())
    // Widgets follow their page to its new number.
    val moved = kept.withIndex().mapNotNull { (to, from) -> bands[from]?.let { to to it } }.toMap()
    return copy(pages = kept.map { pages[it] }, bands = moved)
}

/** The widget [id] and the page it is on. */
fun HomeLayout.findWidget(id: String): Pair<Int, HomeWidget>? {
    for ((page, widgets) in bands) widgets.firstOrNull { it.id == id }?.let { return page to it }
    return null
}

/**
 * Adds [widget] below the widgets [page] already has; the icons it displaces move on to the
 * following pages. Null when the page has no room left for it.
 */
fun HomeLayout.addWidget(page: Int, widget: HomeWidget, shape: PageShape): HomeLayout? {
    if (page !in 0..pages.size) return null
    val band = widgetsOn(page) + widget
    if (!WidgetBand.fits(band, shape.rows)) return null
    // One past the last page: the widget starts a page of its own.
    val grown = if (page == pages.size) pages + listOf(emptyList()) else pages
    return copy(pages = grown, bands = bands + (page to band)).fitted(shape)
}

/** The layout without the widget [id]; the icons below it move up. */
fun HomeLayout.removeWidget(id: String): HomeLayout {
    val (page, widget) = findWidget(id) ?: return this
    val rest = widgetsOn(page) - widget
    // A stack left with one widget is a widget on its own again.
    val band = rest.mapIndexed { index, other ->
        val alone = rest.getOrNull(index - 1)?.stack != other.stack && rest.getOrNull(index + 1)?.stack != other.stack
        if (alone && other.stack.isNotEmpty()) other.copy(stack = "") else other
    }
    return copy(bands = if (band.isEmpty()) bands - page else bands + (page to band))
}

/**
 * Puts [widget] in the place of the widget [onto], behind it and whatever is stacked there
 * already; it takes that place's size. Null when [onto] is gone or its stack is full.
 */
fun HomeLayout.stackWidget(onto: String, widget: HomeWidget): HomeLayout? {
    val (page, target) = findWidget(onto) ?: return null
    val band = widgetsOn(page)
    val members = WidgetBand.stackOf(band, target)
    if (members.size >= WidgetBand.MAX_STACK) return null
    val stack = target.stack.ifEmpty { "s${target.id}" }
    val stacked = band.map { if (it.id == onto) it.copy(stack = stack) else it }.toMutableList()
    stacked.add(band.indexOf(members.last()) + 1, widget.copy(size = target.size, stack = stack))
    return copy(bands = bands + (page to stacked))
}

/**
 * Moves the widget [id], with whatever is stacked with it, to [page]: before the [index]-th of
 * the places that page has without it, or after them all. One page past the last starts a
 * page. Icons the widget displaces move on. Null when it is not there or [page] has no room.
 */
fun HomeLayout.moveWidget(id: String, page: Int, index: Int, shape: PageShape): HomeLayout? {
    val (from, widget) = findWidget(id) ?: return null
    if (page !in 0..pages.size) return null
    val moving = WidgetBand.stackOf(widgetsOn(from), widget)
    val left = widgetsOn(from) - moving.toSet()
    val target = if (page == from) left else widgetsOn(page)
    val fronts = WidgetBand.fronts(target)
    // Always before a place's first widget: a stack is never split by a newcomer.
    val at = if (index >= fronts.size) target.size else target.indexOf(fronts[index.coerceAtLeast(0)])
    val placed = target.take(at) + moving + target.drop(at)
    if (!WidgetBand.fits(placed, shape.rows)) return null
    val without = if (page == from || left.isNotEmpty()) bands + (from to left) else bands - from
    val grown = if (page == pages.size) pages + listOf(emptyList()) else pages
    return copy(pages = grown, bands = without + (page to placed)).fitted(shape)
}

/** Gives the widget [id] another size. Null when its page has no room for that size. */
fun HomeLayout.resizeWidget(id: String, size: WidgetSize, shape: PageShape): HomeLayout? {
    val (page, widget) = findWidget(id) ?: return null
    if (widget.size == size) return this
    // Everything stacked in the same place changes size with it.
    val together = WidgetBand.stackOf(widgetsOn(page), widget).map { it.id }.toSet()
    val band = widgetsOn(page).map { if (it.id in together) it.copy(size = size) else it }
    if (!WidgetBand.fits(band, shape.rows)) return null
    return copy(bands = bands + (page to band)).fitted(shape)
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
