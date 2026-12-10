package app.lucent.launcher.migration

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import java.net.URISyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the home screen of the launcher the phone came with. */
interface LauncherLayoutSource {
    suspend fun read(): ForeignRead
}

/**
 * Asks the phone's other home screen apps for the table most of them keep their home screen
 * in, and have kept it in since the first Android launcher: `favorites`, behind an address
 * that ends in `.settings`.
 *
 * Whether the answer comes is the other launcher's decision. It guards the table with a
 * permission of its own; some grant it to any app that asks in its manifest, as Lucent does,
 * and some keep it for themselves. Nothing is written, ever: this only reads.
 */
class SystemLauncherLayoutSource(private val context: Context) : LauncherLayoutSource {
    private class Candidate(val label: String, val authority: String)

    override suspend fun read(): ForeignRead = withContext(Dispatchers.IO) {
        var refused: String? = null
        for (candidate in candidates()) {
            try {
                val items = query(candidate.authority) ?: continue
                if (items.isNotEmpty()) return@withContext ForeignRead.Layout(candidate.label, items)
            } catch (_: SecurityException) {
                refused = refused ?: candidate.label
            } catch (_: IllegalArgumentException) {
                // An address this launcher does not answer to.
            } catch (_: IllegalStateException) {
                // A table laid out in a way that cannot be read.
            }
        }
        refused?.let { ForeignRead.Refused(it) } ?: ForeignRead.Unavailable
    }

    /** The other home screen apps of the phone and the addresses their table may be at. */
    private fun candidates(): List<Candidate> {
        val packages = context.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = packages.queryIntentActivities(home, 0)
            .map { it.activityInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
        val candidates = ArrayList<Candidate>()
        for (launcher in launchers) {
            val label = launcher.applicationInfo.loadLabel(packages).toString()
            val declared = try {
                packages.getPackageInfo(launcher.packageName, PackageManager.GET_PROVIDERS).providers.orEmpty()
                    .flatMap { it.authority.orEmpty().split(';') }
                    .filter { it.endsWith(SETTINGS_SUFFIX) }
            } catch (_: PackageManager.NameNotFoundException) {
                emptyList()
            }
            (declared + (launcher.packageName + SETTINGS_SUFFIX)).distinct().forEach {
                candidates += Candidate(label, it)
            }
        }
        return candidates.distinctBy { it.authority }
    }

    /** The rows at [authority]; null when nothing answers there. */
    private fun query(authority: String): List<ForeignItem>? {
        val table = Uri.parse("content://$authority/favorites?notify=false")
        val cursor = context.contentResolver.query(table, null, null, null, null) ?: return null
        return cursor.use(::rows)
    }

    private fun rows(cursor: Cursor): List<ForeignItem> {
        val id = cursor.getColumnIndex("_id")
        val type = cursor.getColumnIndex("itemType")
        val container = cursor.getColumnIndex("container")
        if (id < 0 || type < 0 || container < 0) return emptyList()
        val screen = cursor.getColumnIndex("screen")
        val cellX = cursor.getColumnIndex("cellX")
        val cellY = cursor.getColumnIndex("cellY")
        val intent = cursor.getColumnIndex("intent")
        val title = cursor.getColumnIndex("title")
        val rank = cursor.getColumnIndex("rank")

        fun int(column: Int) = if (column >= 0 && !cursor.isNull(column)) cursor.getInt(column) else 0
        val items = ArrayList<ForeignItem>(cursor.count)
        while (cursor.moveToNext()) {
            val component = if (intent >= 0) component(cursor.getString(intent)) else null
            val kind = when (cursor.getInt(type)) {
                TYPE_APPLICATION -> ForeignItem.Kind.App

                // A shortcut that simply opens an app is that app; one that opens something
                // inside an app has no place on Lucent's pages.
                TYPE_SHORTCUT -> if (component != null) ForeignItem.Kind.App else ForeignItem.Kind.Other

                TYPE_FOLDER -> ForeignItem.Kind.Folder

                TYPE_WIDGET, TYPE_CUSTOM_WIDGET -> ForeignItem.Kind.Widget

                else -> ForeignItem.Kind.Other
            }
            items += ForeignItem(
                id = cursor.getLong(id),
                kind = kind,
                container = cursor.getLong(container),
                screen = int(screen),
                cellX = int(cellX),
                cellY = int(cellY),
                component = component,
                title = if (title >= 0) cursor.getString(title) else null,
                rank = int(rank),
            )
        }
        return items
    }

    /** The activity a stored intent opens, when it names one and asks for nothing more. */
    private fun component(intent: String?): ComponentName? {
        if (intent.isNullOrEmpty()) return null
        return try {
            val parsed = Intent.parseUri(intent, 0)
            parsed.component?.takeIf { parsed.data == null }
        } catch (_: URISyntaxException) {
            null
        }
    }

    private companion object {
        const val SETTINGS_SUFFIX = ".settings"
        const val TYPE_APPLICATION = 0
        const val TYPE_SHORTCUT = 1
        const val TYPE_FOLDER = 2
        const val TYPE_WIDGET = 4
        const val TYPE_CUSTOM_WIDGET = 5
    }
}
