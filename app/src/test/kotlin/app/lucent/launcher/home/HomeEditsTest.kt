package app.lucent.launcher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeEditsTest {
    private val apps = testApps(12)
    private val items = apps.map { HomeItem.App(it) }

    /** Dock: 0, 1. Page one: 2..6. Page two: 7..11. */
    private val layout = HomeLayout(dock = items.take(2), pages = listOf(items.subList(2, 7), items.drop(7)))

    private fun HomeLayout.keys() = (dock + items).flatMap { it.apps() }.map { it.key }.sorted()

    @Test
    fun `moving within a page reorders it and loses nothing`() {
        val moved = layout.move(items[2].key, Slot.Page(0, 3), capacity = 8)!!
        assertEquals(listOf(items[3], items[4], items[5], items[2], items[6]), moved.pages[0])
        assertEquals(layout.keys(), moved.keys())
    }

    @Test
    fun `moving to another page takes the item off the first`() {
        val moved = layout.move(items[2].key, Slot.Page(1, 0), capacity = 8)!!
        assertEquals(items.subList(3, 7), moved.pages[0])
        assertEquals(listOf(items[2]) + items.drop(7), moved.pages[1])
    }

    @Test
    fun `a full page hands its last item to the next`() {
        val moved = layout.move(items[7].key, Slot.Page(0, 0), capacity = 5)!!
        assertEquals(listOf(items[7]) + items.subList(2, 6), moved.pages[0])
        assertEquals(listOf(items[6]) + items.drop(8), moved.pages[1])
    }

    @Test
    fun `dropping past the last page starts a new one`() {
        val moved = layout.move(items[2].key, Slot.Page(2, 0), capacity = 8)!!
        assertEquals(3, moved.pages.size)
        assertEquals(listOf(items[2]), moved.pages[2])
    }

    @Test
    fun `the dock takes icons until it is full, then refuses`() {
        var current = layout
        current = current.move(items[2].key, Slot.Dock(1), capacity = 8)!!
        assertEquals(listOf(items[0], items[2], items[1]), current.dock)
        current = current.move(items[3].key, Slot.Dock(9), capacity = 8)!!
        assertEquals("an index past the end appends", items[3], current.dock.last())
        assertNull("a fifth icon does not fit", current.move(items[4].key, Slot.Dock(0), capacity = 8))
    }

    @Test
    fun `an emptied page stays until asked to go`() {
        val single = HomeLayout(pages = listOf(listOf(items[0]), listOf(items[1])))
        val moved = single.move(items[0].key, Slot.Page(1, 0), capacity = 8)!!
        assertEquals("page numbers must stay valid during a drag", 2, moved.pages.size)
        assertEquals(listOf(listOf(items[0], items[1])), moved.withoutEmptyPages().pages)
        assertEquals("one page always remains", 1, HomeLayout().withoutEmptyPages().pages.size)
    }

    @Test
    fun `an app dropped on an app makes a folder where the second one was`() {
        val merged = layout.merge(items[2].key, items[5].key, newFolderId = "a")!!
        val folder = merged.pages[0][2] as HomeItem.Folder
        assertEquals(listOf(apps[5], apps[2]), folder.apps)
        assertEquals(listOf(items[3], items[4], folder, items[6]), merged.pages[0])
        assertEquals(layout.keys(), merged.keys())
    }

    @Test
    fun `an app dropped on a folder joins it, until the folder is full`() {
        val folder = HomeItem.Folder("a", apps.subList(2, 10))
        val withFolder = HomeLayout(pages = listOf(listOf(folder, items[10], items[11])))
        val joined = withFolder.merge(items[10].key, folder.key, "unused")!!
        assertEquals(apps.subList(2, 11), (joined.pages[0][0] as HomeItem.Folder).apps)
        assertNull("nine apps is all a folder holds", joined.merge(items[11].key, folder.key, "unused"))
    }

    @Test
    fun `folders do not go into folders and nothing merges with itself`() {
        val folder = HomeItem.Folder("a", apps.subList(0, 2))
        assertFalse(canMerge(folder, items[5]))
        assertFalse(canMerge(items[5], items[5]))
        assertTrue(canMerge(items[5], items[6]))
        assertTrue(canMerge(items[5], folder))
    }

    @Test
    fun `an app can be taken out of a folder, and the last one out removes it`() {
        val folder = HomeItem.Folder("a", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(pages = listOf(listOf(folder, items[4])))
        val once = withFolder.move(apps[2].key, Slot.Page(0, 2), capacity = 8)!!
        assertEquals(listOf(folder.copy(apps = listOf(apps[3])), items[4], items[2]), once.pages[0])
        val twice = once.move(apps[3].key, Slot.Page(0, 0), capacity = 8)!!
        assertEquals("an empty folder is gone", listOf(items[3], items[4], items[2]), twice.pages[0])
    }

    @Test
    fun `the apps of a folder are put in another order, and nothing else is accepted`() {
        val folder = HomeItem.Folder("a", listOf(apps[2], apps[3], apps[4]))
        val layout = HomeLayout(dock = listOf(items[0]), pages = listOf(listOf(items[1], folder)))
        val order = listOf(apps[4].key, apps[2].key, apps[3].key)
        val reordered = layout.reorderFolder("a", order)
        assertEquals(listOf(items[1], folder.copy(apps = listOf(apps[4], apps[2], apps[3]))), reordered.pages[0])
        assertEquals(layout.dock, reordered.dock)

        assertEquals("an app missing", layout, layout.reorderFolder("a", order.take(2)))
        assertEquals("a stranger", layout, layout.reorderFolder("a", order.take(2) + apps[9].key))
        assertEquals("one named twice", layout, layout.reorderFolder("a", listOf(order[0], order[0], order[1])))
        assertEquals("no such folder", layout, layout.reorderFolder("b", order))
    }

    @Test
    fun `renaming trims, and a blank name returns to the default`() {
        val folder = HomeItem.Folder("a", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(dock = listOf(folder))
        assertEquals("Jeux", (withFolder.renameFolder("a", "  Jeux ").dock[0] as HomeItem.Folder).name)
        assertNull((withFolder.renameFolder("a", "Jeux").renameFolder("a", "   ").dock[0] as HomeItem.Folder).name)
    }

    @Test
    fun `history steps back and forth and forgets the future after a new change`() {
        val history = History<String>()
        assertFalse(history.canUndo)
        history.record("a")
        history.record("b")
        assertEquals("b", history.undo("c"))
        assertEquals("a", history.undo("b"))
        assertNull(history.undo("a"))
        assertEquals("b", history.redo("a"))
        history.record("b")
        assertFalse("a new change discards what was undone", history.canRedo)
        assertTrue(history.canUndo)
    }

    @Test
    fun `history keeps only the most recent steps`() {
        val history = History<Int>(limit = 3)
        (1..10).forEach(history::record)
        assertEquals(10, history.undo(11))
        assertEquals(9, history.undo(10))
        assertEquals(8, history.undo(9))
        assertNull(history.undo(8))
    }

    @Test
    fun `an app taken off the home screen leaves its place and can be put back`() {
        val hidden = layout.hide(items[3].key)
        assertFalse(hidden.holds(items[3].key))
        assertEquals(setOf(items[3].key), hidden.hidden)
        assertEquals(layout.keys() - items[3].key, hidden.keys())
        // Hiding what is not there changes nothing.
        assertEquals(hidden, hidden.hide(items[3].key))

        val back = hidden.show(apps[3], capacity = 8)
        assertTrue(back.holds(items[3].key))
        assertEquals(emptySet<String>(), back.hidden)
        assertEquals(items[3], back.pages.last().last())
        assertEquals(back, back.show(apps[3], capacity = 8))
    }

    @Test
    fun `hiding an app inside a folder empties the folder with it, and edits keep what is hidden`() {
        val folder = HomeItem.Folder("f", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(dock = items.take(2), pages = listOf(listOf(folder, items[4])))
        val hidden = withFolder.hide(apps[2].key).hide(apps[3].key)
        assertEquals(listOf(items[4]), hidden.pages.single())
        assertEquals(setOf(apps[2].key, apps[3].key), hidden.hidden)

        assertEquals(hidden.hidden, hidden.remove(items[4].key).hidden)
        assertEquals(hidden.hidden, hidden.move(items[0].key, Slot.Page(0, 0), capacity = 8)!!.hidden)
        assertEquals(hidden.hidden, hidden.merge(items[0].key, items[4].key, "n")!!.hidden)
        assertEquals(hidden.hidden, hidden.fitted(1).withoutEmptyPages().hidden)
    }

    @Test
    fun `an app put back onto a full last page starts a new one`() {
        val hidden = layout.hide(items[11].key)
        val back = hidden.show(apps[11], capacity = 4)
        assertEquals(items[11], back.pages.last().last())
        assertTrue(back.pages.all { it.size <= 4 })
        assertEquals(layout.keys(), back.keys())
    }
}
