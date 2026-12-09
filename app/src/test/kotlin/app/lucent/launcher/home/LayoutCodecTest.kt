package app.lucent.launcher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LayoutCodecTest {
    private val apps = testApps(10)
    private val items = apps.map { HomeItem.App(it) }

    @Test
    fun `a layout survives being written and read back`() {
        val layout = HomeLayout(
            dock = listOf(items[0], HomeItem.Folder("d", listOf(apps[1], apps[2]), name = "Outils")),
            pages = listOf(
                listOf(items[3], HomeItem.Folder("p", listOf(apps[4], apps[5]))),
                emptyList(),
                listOf(items[6]),
            ),
        )
        val decoded = LayoutCodec.decode(LayoutCodec.encode(layout.toStored()))!!
        assertEquals(layout.toStored(), decoded)
    }

    @Test
    fun `folder names may hold tabs, line breaks and backslashes`() {
        val name = "a\tb\nc\\d"
        val stored = StoredLayout(emptyList(), listOf(listOf(StoredItem.Folder("f", name, listOf("k")))))
        assertEquals(stored, LayoutCodec.decode(LayoutCodec.encode(stored)))
    }

    @Test
    fun `text that is not a layout is refused, records from the future are skipped`() {
        assertNull(LayoutCodec.decode(""))
        assertNull(LayoutCodec.decode("something else"))
        val decoded = LayoutCodec.decode("lucent-layout\t1\ndock\npage\nwidget\tclock\napp\tk\n")!!
        assertEquals(listOf(listOf(StoredItem.App("k"))), decoded.pages)
    }

    @Test
    fun `reconciling keeps the arrangement, drops what is gone and adds what is new`() {
        val stored = StoredLayout(
            dock = listOf(StoredItem.App(apps[0].key), StoredItem.App("gone@0")),
            pages = listOf(
                listOf(StoredItem.Folder("f", "Jeux", listOf(apps[1].key, "gone2@0")), StoredItem.App(apps[2].key)),
                listOf(StoredItem.Folder("empty", null, listOf("gone3@0"))),
                listOf(StoredItem.App(apps[3].key)),
            ),
        )
        val layout = reconcile(stored, apps.take(6))
        assertEquals(listOf(items[0]), layout.dock)
        assertEquals(
            listOf(
                listOf(HomeItem.Folder("f", listOf(apps[1]), "Jeux"), items[2]),
                // The page whose only folder emptied is gone; new apps join the last page.
                listOf(items[3], items[4], items[5]),
            ),
            layout.pages,
        )
    }

    @Test
    fun `reconciling never shows an app twice nor loses one`() {
        val stored = StoredLayout(
            dock = (0..5).map { StoredItem.App(apps[it].key) },
            pages = listOf(
                listOf(StoredItem.App(apps[0].key), StoredItem.Folder("f", null, listOf(apps[0].key, apps[6].key))),
            ),
        )
        val layout = reconcile(stored, apps)
        val keys = layout.apps.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(apps.map { it.key }.toSet(), keys.toSet())
        assertEquals("a dock holds four", DOCK_CAPACITY, layout.dock.size)
    }

    @Test
    fun `a folder stored with more apps than it holds releases the rest`() {
        val stored =
            StoredLayout(emptyList(), listOf(listOf(StoredItem.Folder("f", null, testApps(12).map { it.key }))))
        val layout = reconcile(stored, testApps(12))
        assertEquals(FOLDER_CAPACITY, (layout.pages[0][0] as HomeItem.Folder).apps.size)
        assertEquals(12, layout.apps.size)
        assertTrue(layout.pages[0].drop(1).all { it is HomeItem.App })
    }

    @Test
    fun `apps taken off the home screen are remembered, and stay off it`() {
        val layout = HomeLayout(
            dock = listOf(items[0]),
            pages = listOf(items.subList(1, 6)),
        ).hide(apps[2].key).hide(apps[0].key)
        assertEquals(setOf(apps[0].key, apps[2].key), layout.hidden)
        val stored = LayoutCodec.decode(LayoutCodec.encode(layout.toStored()))!!
        assertEquals(layout.toStored(), stored)

        // Six apps installed, two hidden: four on the pages, and a seventh that arrives joins them.
        val back = reconcile(stored, apps.take(7))
        assertEquals(layout.hidden, back.hidden)
        assertEquals(listOf(items[1], items[3], items[4], items[5], items[6]), back.pages.single())
        assertEquals(emptyList<HomeItem>(), back.dock)
    }

    @Test
    fun `a hidden app that was uninstalled is forgotten, so that it returns like any new app`() {
        val stored =
            StoredLayout(
                emptyList(),
                listOf(listOf(StoredItem.App(apps[0].key))),
                hidden = listOf(apps[1].key, "gone@0"),
            )
        assertEquals(setOf(apps[1].key), reconcile(stored, apps.take(2)).hidden)
        val after = reconcile(stored, apps.take(1))
        assertEquals(emptySet<String>(), after.hidden)
        // Reinstalled later, it is dealt onto a page again.
        assertEquals(listOf(items[0], items[1]), reconcile(after.toStored(), apps.take(2)).pages.single())
    }

    @Test
    fun `a layout written before apps could be hidden still reads`() {
        val decoded = LayoutCodec.decode("lucent-layout\t1\ndock\npage\napp\tk\n")!!
        assertEquals(emptyList<String>(), decoded.hidden)
    }
}
