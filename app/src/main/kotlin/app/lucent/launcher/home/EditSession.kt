package app.lucent.launcher.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How a drag ended. */
class Drop(
    /** The layout to keep. */
    val layout: HomeLayout,
    val changed: Boolean,
    /** Key of the folder (or app turned folder) the item was dropped into, if any. */
    val into: String?,
)

/**
 * Edit mode and the drag in progress, as a state machine fed with what the dragged item is
 * over and the current time. It owns no clock and no geometry, so every rule here (when
 * icons make room, when a folder is offered, when the page turns) can be tested as is.
 *
 * @param newFolderId identity for a folder made by a drop.
 * @param turnPage asked to move by one page; answers whether there was a page to go to.
 */
@Stable
class EditSession(private val newFolderId: () -> String, private val turnPage: (direction: Int) -> Boolean) {
    var editing by mutableStateOf(false)

    /** The item in the air, from pick-up until it has landed. */
    var dragged by mutableStateOf<HomeItem?>(null)
        private set

    /** What the screen shows while dragging: the layout with room made for the item. */
    var preview by mutableStateOf<HomeLayout?>(null)
        private set

    /** Key of the item that would take the dragged app in if it were dropped now. */
    var mergeTarget by mutableStateOf<String?>(null)
        private set

    /** False once the finger is up and the item is only flying to its place. */
    var held by mutableStateOf(false)
        private set

    private var original = HomeLayout()
    private var floor = HomeLayout()
    private var shape = PageShape.cells(1)
    private var pending: Hit = Hit.None
    private var pendingSince = 0L
    private var applied: Hit = Hit.None

    /** How many icons the dock would hold with the dragged item in it. */
    val dockSlots: Int get() = floor.dock.size + 1

    /**
     * Picks [item] up. [layout] is what is on screen, fitted to [capacity] items a page. An
     * app picked out of a folder is in nobody's way until it is over a place.
     */
    fun begin(item: HomeItem, layout: HomeLayout, capacity: Int) = begin(item, layout, PageShape.cells(capacity))

    /** As above, on a screen of [shape], where a page's widgets take rows from its icons. */
    fun begin(item: HomeItem, layout: HomeLayout, shape: PageShape) {
        original = layout
        floor = layout.remove(item.key)
        this.shape = shape
        val topLevel = (layout.dock + layout.items).any { it.key == item.key }
        preview = if (topLevel) layout else floor
        dragged = item
        held = true
        mergeTarget = null
        pending = Hit.None
        applied = Hit.None
    }

    /** Call on every frame of a drag with what the item is over. */
    fun hover(hit: Hit, nowMillis: Long) {
        if (!held) return
        if (hit != pending) {
            pending = hit
            pendingSince = nowMillis
        }
        val dwell = when (hit) {
            is Hit.Cell -> if (hit.inner) MERGE_DWELL_MILLIS else REORDER_DWELL_MILLIS

            is Hit.DockSlot -> REORDER_DWELL_MILLIS

            is Hit.Edge -> EDGE_DWELL_MILLIS

            Hit.None -> {
                mergeTarget = null
                applied = Hit.None
                return
            }
        }
        if (nowMillis - pendingSince < dwell) return
        if (hit is Hit.Edge) {
            mergeTarget = null
            // Holding on keeps turning, one page per dwell.
            if (turnPage(hit.direction)) pendingSince = nowMillis
            return
        }
        if (hit == applied) return
        applied = hit
        apply(hit)
    }

    private fun apply(hit: Hit) {
        val item = dragged ?: return
        val shown = preview ?: return
        when (hit) {
            is Hit.Cell -> {
                val occupant = shown.pages.getOrNull(hit.page)?.getOrNull(hit.index)
                if (hit.inner && occupant != null && canMerge(item, occupant)) {
                    mergeTarget = occupant.key
                    return
                }
                mergeTarget = null
                if (occupant?.key == item.key) return
                val index = hit.index.coerceAtMost(floor.pages.getOrNull(hit.page)?.size ?: 0)
                floor.insert(item, Slot.Page(hit.page, index), shape)?.let { preview = it }
            }

            is Hit.DockSlot -> {
                mergeTarget = null
                floor.insert(item, Slot.Dock(hit.index), shape)?.let { preview = it }
            }

            is Hit.Edge, Hit.None -> Unit
        }
    }

    /**
     * Lets go. The item stays [dragged] (and hidden in the grid) until [finish], so that it
     * can be flown to its place first.
     */
    fun drop(): Drop {
        val item = dragged
        held = false
        val target = mergeTarget
        mergeTarget = null
        if (item == null) return Drop(original, changed = false, into = null)
        val merged = target?.let { original.merge(item.key, it, newFolderId()) }
        if (merged != null) {
            preview = merged
            // An app dropped on an app becomes a folder with a new key, in the same place.
            return Drop(merged, changed = true, into = folderKeyHolding(merged, item.key))
        }
        val placed = preview?.takeIf { shown -> (shown.dock + shown.items).any { it.key == item.key } }
        // Never over a place: the item goes back where it came from.
        val result = placed ?: original
        preview = result
        return Drop(result, changed = result != original, into = null)
    }

    /** The item has landed (or the drag was abandoned): the grid shows it again. */
    fun finish() {
        dragged = null
        preview = null
        held = false
        mergeTarget = null
    }

    private fun folderKeyHolding(layout: HomeLayout, appKey: String): String? = (layout.dock + layout.items)
        .firstOrNull { it is HomeItem.Folder && it.apps.any { app -> app.key == appKey } }
        ?.key

    companion object {
        /** Passing over an icon on the way elsewhere must not shove it aside. */
        const val REORDER_DWELL_MILLIS = 140L

        /** Shorter than the reorder dwell: aiming at an icon's middle offers the folder first. */
        const val MERGE_DWELL_MILLIS = 70L
        const val EDGE_DWELL_MILLIS = 550L
    }
}
