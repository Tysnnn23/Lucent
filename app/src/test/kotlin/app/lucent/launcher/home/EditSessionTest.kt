package app.lucent.launcher.home

import androidx.compose.ui.geometry.Offset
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
class EditSessionTest {
    private val apps = testApps(12)
    private val items = apps.map { HomeItem.App(it) }
    private val layout = HomeLayout(dock = items.take(2), pages = listOf(items.subList(2, 8), items.drop(8)))
    private val turns = ArrayList<Int>()
    private var canTurn = true
    private val session = EditSession(newFolderId = { "new" }) { direction ->
        turns += direction
        canTurn
    }

    private fun hoverFor(hit: Hit, from: Long, millis: Long) {
        session.hover(hit, from)
        session.hover(hit, from + millis)
    }

    @Test
    fun `icons make room only after the item has lingered`() {
        session.begin(items[2], layout, capacity = 8)
        val hit = Hit.Cell(page = 0, index = 3, inner = false)
        session.hover(hit, 0)
        session.hover(hit, EditSession.REORDER_DWELL_MILLIS - 1)
        assertEquals("passing over must not shove icons aside", layout, session.preview)
        session.hover(hit, EditSession.REORDER_DWELL_MILLIS)
        assertEquals(listOf(items[3], items[4], items[5], items[2], items[6], items[7]), session.preview!!.pages[0])
    }

    @Test
    fun `dropping after a reorder keeps it`() {
        session.begin(items[2], layout, capacity = 8)
        hoverFor(Hit.Cell(0, 5, inner = false), 0, 200)
        val drop = session.drop()
        assertTrue(drop.changed)
        assertNull(drop.into)
        assertEquals(items[2], drop.layout.pages[0].last())
        assertEquals("the item stays hidden until it has landed", items[2], session.dragged)
        session.finish()
        assertNull(session.dragged)
        assertNull(session.preview)
    }

    @Test
    fun `a cell past the last item means the end of the page`() {
        session.begin(items[2], layout, capacity = 8)
        hoverFor(Hit.Cell(1, 7, inner = false), 0, 200)
        assertEquals(items.drop(8) + items[2], session.drop().layout.pages[1])
    }

    @Test
    fun `the middle of an icon offers a folder and leaves the others where they are`() {
        session.begin(items[2], layout, capacity = 8)
        hoverFor(Hit.Cell(0, 3, inner = true), 0, EditSession.MERGE_DWELL_MILLIS)
        assertEquals(items[5].key, session.mergeTarget)
        assertEquals(layout, session.preview)
        val drop = session.drop()
        val folder = drop.layout.pages[0][2] as HomeItem.Folder
        assertEquals(listOf(apps[5], apps[2]), folder.apps)
        assertEquals("the icon flies into the new folder", folder.key, drop.into)
    }

    @Test
    fun `moving off the middle withdraws the offer`() {
        session.begin(items[2], layout, capacity = 8)
        hoverFor(Hit.Cell(0, 3, inner = true), 0, 100)
        session.hover(Hit.None, 150)
        assertNull(session.mergeTarget)
        assertFalse(session.drop().changed)
    }

    @Test
    fun `a folder in the air only reorders`() {
        val folder = HomeItem.Folder("f", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(pages = listOf(listOf(folder, items[4], items[5])))
        session.begin(folder, withFolder, capacity = 8)
        hoverFor(Hit.Cell(0, 2, inner = true), 0, 300)
        assertNull(session.mergeTarget)
        assertEquals(listOf(items[4], items[5], folder), session.preview!!.pages[0])
    }

    @Test
    fun `the dock takes the item when it has room`() {
        session.begin(items[2], layout, capacity = 8)
        assertEquals(3, session.dockSlots)
        hoverFor(Hit.DockSlot(1), 0, 200)
        assertEquals(listOf(items[0], items[2], items[1]), session.drop().layout.dock)
    }

    @Test
    fun `holding against an edge turns pages, one per dwell, while there are pages`() {
        session.begin(items[2], layout, capacity = 8)
        val edge = Hit.Edge(1)
        session.hover(edge, 0)
        session.hover(edge, EditSession.EDGE_DWELL_MILLIS - 1)
        assertTrue(turns.isEmpty())
        session.hover(edge, EditSession.EDGE_DWELL_MILLIS)
        session.hover(edge, EditSession.EDGE_DWELL_MILLIS + 10)
        assertEquals("not twice within one dwell", listOf(1), turns)
        session.hover(edge, EditSession.EDGE_DWELL_MILLIS * 2)
        assertEquals(listOf(1, 1), turns)
    }

    @Test
    fun `an app taken out of a folder and dropped nowhere goes back in`() {
        val folder = HomeItem.Folder("f", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(pages = listOf(listOf(folder, items[4])))
        session.begin(HomeItem.App(apps[2]), withFolder, capacity = 8)
        assertEquals(
            "out of everyone's way while in the air",
            listOf(apps[3]),
            (session.preview!!.pages[0][0] as HomeItem.Folder).apps,
        )
        val drop = session.drop()
        assertFalse(drop.changed)
        assertEquals(withFolder, drop.layout)
    }

    @Test
    fun `an app taken out of a folder lands on the page`() {
        val folder = HomeItem.Folder("f", listOf(apps[2], apps[3]))
        val withFolder = HomeLayout(pages = listOf(listOf(folder, items[4])))
        session.begin(HomeItem.App(apps[2]), withFolder, capacity = 8)
        hoverFor(Hit.Cell(0, 1, inner = false), 0, 200)
        val drop = session.drop()
        assertEquals(listOf(folder.copy(apps = listOf(apps[3])), items[2], items[4]), drop.layout.pages[0])
    }

    @Test
    fun `nothing moves once the finger is up`() {
        session.begin(items[2], layout, capacity = 8)
        session.drop()
        hoverFor(Hit.Cell(0, 5, inner = false), 0, 500)
        assertEquals(layout, session.preview)
    }

    @Test
    fun `a drag position reads as dock, edge, cell or nothing`() {
        val grid = GridGeometry(
            top = 100f,
            width = 400f,
            height = 600f,
            sidePadding = 20f,
            columns = 4,
            rows = 6,
            iconSize = 60f,
            contentHeight = 80f,
        )
        val dock = DockGeometry(left = 10f, top = 760f, width = 380f, height = 90f, sidePadding = 14f, iconSize = 60f)
        val geometry = HomeGeometry(grid, dock, edgeWidth = 30f, innerRadius = 24f)
        assertEquals(Hit.Edge(-1), geometry.hit(Offset(10f, 300f), page = 2, dockSlots = 3))
        assertEquals(Hit.Edge(1), geometry.hit(Offset(395f, 300f), page = 2, dockSlots = 3))
        assertEquals(Hit.None, geometry.hit(Offset(200f, 50f), page = 2, dockSlots = 3))
        assertEquals(Hit.DockSlot(1), geometry.hit(Offset(200f, 800f), page = 2, dockSlots = 3))
        assertEquals("a full dock takes nothing", Hit.None, geometry.hit(Offset(200f, 800f), page = 2, dockSlots = 5))
        val center = grid.iconCenter(5)
        assertEquals(Hit.Cell(2, 5, inner = true), geometry.hit(center, page = 2, dockSlots = 3))
        assertEquals(Hit.Cell(2, 5, inner = false), geometry.hit(center + Offset(40f, 0f), page = 2, dockSlots = 3))
    }

    @Test
    fun `only icons and their captions can be picked up, not the gaps between them`() {
        val grid = GridGeometry(
            top = 100f,
            width = 400f,
            height = 600f,
            sidePadding = 20f,
            columns = 4,
            rows = 6,
            iconSize = 60f,
            contentHeight = 80f,
        )
        val center = grid.iconCenter(6)
        assertEquals(6, grid.iconAt(center, slack = 8f))
        assertEquals("the caption counts", 6, grid.iconAt(center + Offset(0f, 45f), slack = 8f))
        assertNull(grid.iconAt(center + Offset(45f, 0f), slack = 8f))
        assertNull(grid.iconAt(Offset(200f, 20f), slack = 8f))
        val dock = DockGeometry(left = 10f, top = 760f, width = 380f, height = 90f, sidePadding = 14f, iconSize = 60f)
        assertEquals(2, dock.iconAt(dock.slotCenter(2, 4), count = 4, slack = 8f))
        assertNull(dock.iconAt(Offset(dock.slotCenter(2, 4).x, 700f), count = 4, slack = 8f))
    }
}
