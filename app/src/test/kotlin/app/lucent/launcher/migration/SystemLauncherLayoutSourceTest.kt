package app.lucent.launcher.migration

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.ResolveInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.lucent.launcher.migration.ForeignItem.Kind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemLauncherLayoutSourceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A launcher's table: gives back [rows], or refuses to be read. */
    private class Favorites(private val rows: List<Array<Any?>>, private val refuses: Boolean = false) :
        ContentProvider() {
        var asked: Uri? = null

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            args: Array<String>?,
            order: String?,
        ): Cursor {
            asked = uri
            if (refuses) throw SecurityException("Permission Denial: reading the launcher's settings")
            val columns = arrayOf("_id", "title", "intent", "container", "screen", "cellX", "cellY", "itemType", "rank")
            return MatrixCursor(columns).apply { rows.forEach(::addRow) }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    /** Puts another home screen app on the phone, with its table at an address of its own. */
    private fun install(packageName: String, label: String, authority: String?) {
        val app = ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = label
        }
        val info = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = app
            if (authority != null) {
                providers = arrayOf(
                    ProviderInfo().apply {
                        this.authority = authority
                        this.packageName = packageName
                        name = "$packageName.Provider"
                        applicationInfo = app
                    },
                )
            }
        }
        val packages = shadowOf(context.packageManager)
        packages.installPackage(info)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolve = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "$packageName.Home"
                applicationInfo = app
            }
        }
        @Suppress("DEPRECATION")
        packages.addResolveInfoForIntent(home, resolve)
    }

    private fun launch(component: String) =
        "#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;launchFlags=0x10200000;component=$component;end"

    @Test
    fun `the table of the launcher is read with its apps, folders, widgets and their places`() {
        install("vendor.home", "Vendor Home", "vendor.home.settings")
        val table = Favorites(
            listOf(
                arrayOf(1L, "Mail", launch("mail/.Inbox"), -100L, 0, 2, 3, 0, 0),
                arrayOf(2L, "Tools", null, -100L, 1, 0, 0, 2, 0),
                arrayOf(3L, "Maps", launch("maps/maps.Main"), 2L, 0, 0, 0, 0, 4),
                arrayOf(4L, "Clock", null, -100L, 0, 0, 0, 4, 0),
                arrayOf(5L, "Phone", launch("phone/.Dial"), -101L, 1, 1, 0, 0, 0),
                // A shortcut into an app, and a kind this reader has never heard of.
                arrayOf(6L, "A chat", "#Intent;action=android.intent.action.VIEW;end", -100L, 0, 0, 1, 1, 0),
                arrayOf(7L, "?", null, -100L, 0, 0, 2, 97, 0),
            ),
        )
        ShadowContentResolver.registerProviderInternal("vendor.home.settings", table)
        val read = runBlocking { SystemLauncherLayoutSource(context).read() } as ForeignRead.Layout
        assertEquals("Vendor Home", read.launcher)
        assertEquals("favorites", table.asked?.lastPathSegment)
        assertEquals(
            listOf(
                ForeignItem(1, Kind.App, -100, 0, 2, 3, ComponentName("mail", "mail.Inbox"), "Mail"),
                ForeignItem(2, Kind.Folder, -100, 1, 0, 0, null, "Tools"),
                ForeignItem(3, Kind.App, 2, 0, 0, 0, ComponentName("maps", "maps.Main"), "Maps", rank = 4),
                ForeignItem(4, Kind.Widget, -100, 0, 0, 0, null, "Clock"),
                ForeignItem(5, Kind.App, -101, 1, 1, 0, ComponentName("phone", "phone.Dial"), "Phone"),
                ForeignItem(6, Kind.Other, -100, 0, 0, 1, null, "A chat"),
                ForeignItem(7, Kind.Other, -100, 0, 0, 2, null, "?"),
            ),
            read.items,
        )
    }

    @Test
    fun `a launcher that will not be read is named, so that the user can be told`() {
        install("closed.home", "Closed Home", "closed.home.settings")
        ShadowContentResolver.registerProviderInternal("closed.home.settings", Favorites(emptyList(), refuses = true))
        assertEquals(ForeignRead.Refused("Closed Home"), runBlocking { SystemLauncherLayoutSource(context).read() })
    }

    @Test
    fun `a launcher that answers is preferred to one that refuses`() {
        install("closed.home", "Closed Home", "closed.home.settings")
        install("open.home", "Open Home", null)
        ShadowContentResolver.registerProviderInternal("closed.home.settings", Favorites(emptyList(), refuses = true))
        // Not declared where it could be seen, but at the address launchers usually use.
        val rows = listOf<Array<Any?>>(arrayOf(1L, "Mail", launch("mail/.Inbox"), -100L, 0, 0, 0, 0, 0))
        ShadowContentResolver.registerProviderInternal("open.home.settings", Favorites(rows))
        val read = runBlocking { SystemLauncherLayoutSource(context).read() } as ForeignRead.Layout
        assertEquals("Open Home", read.launcher)
        assertEquals(1, read.items.size)
    }

    @Test
    fun `with no other launcher, or one with no such table, there is nothing to take over`() {
        assertEquals(ForeignRead.Unavailable, runBlocking { SystemLauncherLayoutSource(context).read() })
        install("bare.home", "Bare Home", null)
        assertEquals(ForeignRead.Unavailable, runBlocking { SystemLauncherLayoutSource(context).read() })
        assertNull(context.contentResolver.acquireContentProviderClient("bare.home.settings"))
    }
}
