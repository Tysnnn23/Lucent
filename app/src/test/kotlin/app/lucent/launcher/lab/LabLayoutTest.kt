package app.lucent.launcher.lab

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
class LabLayoutTest {
    private fun apps(count: Int) = (0 until count).map {
        AppEntry(ComponentName("pkg$it", "pkg$it.Main"), Process.myUserHandle(), "App $it")
    }

    @Test
    fun `dock apps never appear on the page or in the folder`() {
        val all = apps(60)
        val dock = all.slice(listOf(3, 10, 20, 40))
        val layout = labLayout(all, dock)
        val dockKeys = dock.map { it.key }.toSet()
        val pageKeys = layout.grid.filterIsInstance<GridItem.App>().map { it.entry.key }
        assertTrue(pageKeys.none { it in dockKeys })
        assertTrue(layout.folder.none { it.key in dockKeys })
    }

    @Test
    fun `a full device fills the page with one folder at the requested cell`() {
        val layout = labLayout(apps(60), dock = emptyList(), gridCells = 20, folderIndex = 5, folderSize = 9)
        assertEquals(20, layout.grid.size)
        assertEquals(GridItem.Folder, layout.grid[5])
        assertEquals(1, layout.grid.count { it is GridItem.Folder })
        assertEquals(9, layout.folder.size)
        val pageKeys = layout.grid.filterIsInstance<GridItem.App>().map { it.entry.key }.toSet()
        assertTrue("folder shows apps that are not already on the page", layout.folder.none { it.key in pageKeys })
    }

    @Test
    fun `a sparse device still gets a folder`() {
        val layout = labLayout(apps(3), dock = emptyList())
        assertEquals(1, layout.grid.count { it is GridItem.Folder })
        assertEquals(3, layout.folder.size)
        assertEquals("folder index is clamped", GridItem.Folder, layout.grid.last())
    }

    @Test
    fun `no apps means no folder and no crash`() {
        val layout = labLayout(emptyList(), dock = emptyList())
        assertTrue(layout.grid.isEmpty())
        assertTrue(layout.folder.isEmpty())
    }
}
