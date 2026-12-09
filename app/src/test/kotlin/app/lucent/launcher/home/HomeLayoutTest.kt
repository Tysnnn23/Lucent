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

internal fun testApps(count: Int) = (0 until count).map {
    AppEntry(ComponentName("pkg$it", "pkg$it.Main"), Process.myUserHandle(), "App $it")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeLayoutTest {
    @Test
    fun `every app is reachable exactly once`() {
        val all = testApps(137)
        val dock = all.slice(listOf(3, 10, 20, 40))
        val layout = defaultHomeLayout(all, dock).fitted(24)
        val keys = layout.apps.map { it.key }
        assertEquals("no app may be lost", all.map { it.key }.toSet(), keys.toSet())
        assertEquals("no app may appear twice", keys.size, keys.toSet().size)
    }

    @Test
    fun `dock apps never appear on a page`() {
        val all = testApps(60)
        val dock = all.slice(listOf(3, 10, 20, 40))
        val layout = defaultHomeLayout(all, dock)
        val dockKeys = dock.map { it.key }.toSet()
        assertEquals(dockKeys, layout.dock.map { it.key }.toSet())
        assertTrue(layout.items.none { it.key in dockKeys })
    }

    @Test
    fun `no apps means an empty layout and still one page`() {
        val layout = defaultHomeLayout(emptyList(), dock = emptyList()).fitted(24)
        assertTrue(layout.items.isEmpty())
        assertEquals(1, layout.pages.size)
    }

    @Test
    fun `items flow across pages in order`() {
        val items = testApps(50).map { HomeItem.App(it) }
        val pages = fitPages(listOf(items), capacity = 24)
        assertEquals(listOf(24, 24, 2), pages.map { it.size })
        assertEquals(items, pages.flatten())
    }

    @Test
    fun `a page that overflows pushes into the next one and leaves the others alone`() {
        val items = testApps(12).map { HomeItem.App(it) }
        val pages = fitPages(listOf(items.take(5), items.subList(5, 8), items.drop(8)), capacity = 4)
        assertEquals(
            listOf(items.take(4), listOf(items[4]) + items.subList(5, 8), items.drop(8)),
            pages,
        )
    }

    @Test
    fun `a layout that already fits is returned as it is`() {
        val layout = HomeLayout(pages = listOf(testApps(3).map { HomeItem.App(it) }))
        assertTrue(layout === layout.fitted(24))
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
