package app.lucent.launcher.home

import android.content.ComponentName
import android.os.Process
import app.lucent.launcher.apps.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeLayoutTest {
    private fun apps(count: Int) = (0 until count).map {
        AppEntry(ComponentName("pkg$it", "pkg$it.Main"), Process.myUserHandle(), "App $it")
    }

    @Test
    fun `every app is reachable exactly once`() {
        val all = apps(137)
        val dock = all.slice(listOf(3, 10, 20, 40))
        val layout = defaultHomeLayout(all, dock)
        val keys = layout.apps.map { it.key }
        assertEquals("no app may be lost", all.map { it.key }.toSet(), keys.toSet())
        assertEquals("no app may appear twice", keys.size, keys.toSet().size)
    }

    @Test
    fun `dock apps never appear on a page or in a folder`() {
        val all = apps(60)
        val dock = all.slice(listOf(3, 10, 20, 40))
        val layout = defaultHomeLayout(all, dock)
        val dockKeys = dock.map { it.key }.toSet()
        val onPages = layout.items.flatMap { item ->
            when (item) {
                is HomeItem.App -> listOf(item.entry.key)
                is HomeItem.Folder -> item.apps.map { it.key }
            }
        }
        assertTrue(onPages.none { it in dockKeys })
    }

    @Test
    fun `a full device gets one folder at the requested cell, holding the tail of the list`() {
        val all = apps(60)
        val layout = defaultHomeLayout(all, dock = emptyList(), folderIndex = 5, folderSize = 9)
        val folders = layout.items.filterIsInstance<HomeItem.Folder>()
        assertEquals(1, folders.size)
        assertEquals(folders.single(), layout.items[5])
        assertEquals(all.takeLast(9), folders.single().apps)
        assertEquals(
            "pages keep the given order",
            all.dropLast(9),
            layout.items.mapNotNull {
                (it as? HomeItem.App)?.entry
            },
        )
    }

    @Test
    fun `a sparse device gets no folder`() {
        val layout = defaultHomeLayout(apps(12), dock = emptyList())
        assertTrue(layout.items.none { it is HomeItem.Folder })
        assertEquals(12, layout.items.size)
    }

    @Test
    fun `no apps means an empty layout and still one page`() {
        val layout = defaultHomeLayout(emptyList(), dock = emptyList())
        assertTrue(layout.items.isEmpty())
        assertEquals(1, paginate(layout.items, columns = 4, rows = 6).size)
    }

    @Test
    fun `items flow across pages in order`() {
        val items = apps(50).map { HomeItem.App(it) }
        val pages = paginate(items, columns = 4, rows = 6)
        assertEquals(listOf(24, 24, 2), pages.map { it.size })
        assertEquals(items, pages.flatten())
    }

    @Test
    fun `rows adapt to the height and stay within bounds`() {
        assertEquals(6, rowsThatFit(availableDp = 660f, rowPitchDp = 100f))
        assertEquals(5, rowsThatFit(availableDp = 599f, rowPitchDp = 100f))
        assertEquals("never fewer than three", 3, rowsThatFit(availableDp = 120f, rowPitchDp = 100f))
        assertEquals("never more than seven", 7, rowsThatFit(availableDp = 2000f, rowPitchDp = 100f))
    }

    @Test
    fun `a slow release lands on the nearest page`() {
        assertEquals(2, settlePage(position = 2.3f, velocity = 0f, startPage = 2, pageCount = 5))
        assertEquals(3, settlePage(position = 2.6f, velocity = 0f, startPage = 2, pageCount = 5))
    }

    @Test
    fun `a flick turns the page even after a short drag`() {
        assertEquals(3, settlePage(position = 2.1f, velocity = 4f, startPage = 2, pageCount = 5))
        assertEquals(1, settlePage(position = 1.9f, velocity = -4f, startPage = 2, pageCount = 5))
    }

    @Test
    fun `a swipe never travels more than one page nor past the ends`() {
        assertEquals(3, settlePage(position = 2.4f, velocity = 40f, startPage = 2, pageCount = 5))
        assertEquals(4, settlePage(position = 4.2f, velocity = 9f, startPage = 4, pageCount = 5))
        assertEquals(0, settlePage(position = -0.2f, velocity = -9f, startPage = 0, pageCount = 5))
        assertEquals(0, settlePage(position = 0f, velocity = 3f, startPage = 0, pageCount = 1))
    }
}
