package app.lucent.launcher.migration

import android.content.ComponentName
import android.os.Process
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.home.HomeWidget
import app.lucent.launcher.home.StoredItem
import app.lucent.launcher.home.WidgetKind
import app.lucent.launcher.home.WidgetSize
import app.lucent.launcher.migration.ForeignItem.Companion.DESKTOP
import app.lucent.launcher.migration.ForeignItem.Companion.DOCK
import app.lucent.launcher.migration.ForeignItem.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ForeignLayoutTest {
    private fun component(index: Int) = ComponentName("app$index", "app$index.Main")

    private val apps = (0 until 40).map { AppEntry(component(it), Process.myUserHandle(), "App $it") }

    private fun key(index: Int) = apps[index].key

    private var nextId = 1L

    private fun app(index: Int, container: Long, screen: Int, x: Int, y: Int, rank: Int = 0) =
        ForeignItem(nextId++, Kind.App, container, screen, x, y, component(index), rank = rank)

    private fun arrange(vararg items: ForeignItem) = ForeignLayout.arrange("Other Home", items.toList(), apps)

    private fun keys(items: List<StoredItem>) = items.map { (it as StoredItem.App).key }

    @Test
    fun `pages keep their order and their icons their reading order, gaps closed`() {
        val imported = arrange(
            // Given out of order, as a table gives them.
            app(5, DESKTOP, screen = 2, x = 0, y = 0),
            app(2, DESKTOP, screen = 0, x = 3, y = 1),
            app(0, DESKTOP, screen = 0, x = 1, y = 0),
            app(1, DESKTOP, screen = 0, x = 3, y = 0),
            app(3, DESKTOP, screen = 1, x = 0, y = 4),
        )
        assertEquals(
            listOf(listOf(key(0), key(1), key(2)), listOf(key(3)), listOf(key(5))),
            imported.stored.pages.map(::keys),
        )
        assertEquals(5, imported.apps)
        assertEquals(0, imported.folders)
    }

    @Test
    fun `the dock is taken in its order, and what Lucent's has no place for opens the first page's end`() {
        val imported = arrange(
            app(9, DESKTOP, 0, 0, 0),
            app(4, DOCK, screen = 4, x = 4, y = 0),
            app(0, DOCK, screen = 0, x = 0, y = 0),
            app(2, DOCK, screen = 2, x = 2, y = 0),
            app(1, DOCK, screen = 1, x = 1, y = 0),
            app(3, DOCK, screen = 3, x = 3, y = 0),
        )
        assertEquals(listOf(key(0), key(1), key(2), key(3)), keys(imported.stored.dock))
        assertEquals(listOf(listOf(key(9), key(4))), imported.stored.pages.map(::keys))
    }

    @Test
    fun `a folder comes with its name and its apps in their order`() {
        val folder = ForeignItem(100, Kind.Folder, DESKTOP, 0, 1, 0, title = "Travel")
        val imported = arrange(
            app(0, DESKTOP, 0, 0, 0),
            folder,
            app(7, container = 100, screen = 0, x = 1, y = 0, rank = 1),
            app(6, container = 100, screen = 0, x = 0, y = 0, rank = 0),
            app(8, container = 100, screen = 0, x = 2, y = 0, rank = 2),
        )
        val page = imported.stored.pages.single()
        assertEquals(StoredItem.App(key(0)), page[0])
        assertEquals(StoredItem.Folder("m100", "Travel", listOf(key(6), key(7), key(8))), page[1])
        assertEquals(1, imported.folders)
        assertEquals(4, imported.apps)
    }

    @Test
    fun `a folder too big for Lucent becomes several side by side, and a folder of one is just its app`() {
        val big = ForeignItem(100, Kind.Folder, DESKTOP, 0, 0, 0, title = "Games")
        val lonely = ForeignItem(200, Kind.Folder, DESKTOP, 0, 1, 0, title = "One")
        val members = (0 until 11).map { app(it, container = 100, screen = 0, x = it % 3, y = it / 3, rank = it) }
        val imported = arrange(big, lonely, app(20, container = 200, screen = 0, x = 0, y = 0), *members.toTypedArray())
        val page = imported.stored.pages.single()
        assertEquals(StoredItem.Folder("m100", "Games", (0 until 9).map(::key)), page[0])
        assertEquals(StoredItem.Folder("m100-2", "Games 2", listOf(key(9), key(10))), page[1])
        assertEquals(StoredItem.App(key(20)), page[2])
        assertEquals(2, imported.folders)
    }

    @Test
    fun `a row others name as their container is a folder whatever it calls itself, unnamed if it has no name`() {
        val odd = ForeignItem(300, Kind.Other, DESKTOP, 0, 0, 0, title = " ")
        val imported =
            arrange(
                odd,
                app(1, container = 300, screen = 0, x = 0, y = 0),
                app(2, container = 300, screen = 0, x = 1, y = 0, rank = 1),
            )
        val folder = imported.stored.pages.single().single() as StoredItem.Folder
        assertEquals(listOf(key(1), key(2)), folder.keys)
        assertNull(folder.name)
    }

    @Test
    fun `widgets and what is not an installed app stay behind and are counted`() {
        val imported = arrange(
            app(0, DESKTOP, 0, 0, 0),
            ForeignItem(50, Kind.Widget, DESKTOP, 0, 0, 1),
            ForeignItem(51, Kind.Widget, DESKTOP, 1, 0, 0),
            ForeignItem(52, Kind.App, DESKTOP, 0, 1, 0, ComponentName("gone", "gone.Main")),
            ForeignItem(53, Kind.Other, DESKTOP, 0, 2, 0),
            // The same app twice is placed once.
            app(0, DESKTOP, 0, 3, 0),
        )
        assertEquals(listOf(listOf(key(0))), imported.stored.pages.map(::keys))
        assertEquals(2, imported.widgetsLeft)
        assertEquals(1, imported.unknownLeft)
        assertEquals(1, imported.apps)
    }

    @Test
    fun `Lucent's own widgets stay, on a page that still exists`() {
        val clock = HomeWidget("w1", WidgetKind.Clock, WidgetSize.Small)
        val imported = ForeignLayout.arrange(
            "Other Home",
            listOf(app(0, DESKTOP, 0, 0, 0), app(1, DESKTOP, 1, 0, 0)),
            apps,
            keep = listOf(0 to clock, 5 to clock.copy(id = "w2")),
        )
        assertEquals(listOf(0 to clock, 1 to clock.copy(id = "w2")), imported.stored.widgets)
    }

    @Test
    fun `nothing readable gives one empty page rather than none`() {
        val imported = arrange(ForeignItem(1, Kind.Widget, DESKTOP, 0, 0, 0))
        assertEquals(1, imported.stored.pages.size)
        assertTrue(imported.stored.pages.single().isEmpty())
        assertEquals(0, imported.apps)
    }
}
