package app.lucent.launcher.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.util.LruCache
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import app.lucent.launcher.icons.IconRenderer
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the home screen gets its apps from. An interface so tests can supply a fixed set. */
interface AppSource {
    suspend fun loadApps(): List<AppEntry>

    /** Masked icon bitmap of [sizePx] pixels, or null when the app has gone away. */
    suspend fun icon(app: AppEntry, sizePx: Int, density: Density): ImageBitmap?

    /**
     * Starts [app]. When [sourceBounds] (in window coordinates of [view]) is given, the system
     * reveals the new window out of that rectangle.
     */
    fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean

    /** Sensible dock contents for a first run. */
    fun defaultDock(apps: List<AppEntry>, slots: Int = 4): List<AppEntry>
}

/**
 * Access to installed apps through [LauncherApps], the API meant for launchers: it respects
 * profiles and needs no permission beyond the manifest's launcher-intent query.
 */
class AppRepository(private val context: Context) : AppSource {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val icons = LruCache<String, ImageBitmap>(ICON_CACHE_ENTRIES)

    override suspend fun loadApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        launcherApps.getActivityList(null, Process.myUserHandle())
            .asSequence()
            .filter { it.componentName.packageName != context.packageName }
            .map { AppEntry(it.componentName, it.user, it.label?.toString().orEmpty()) }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
            .toList()
    }

    /** Rendered off the main thread and cached. */
    override suspend fun icon(app: AppEntry, sizePx: Int, density: Density): ImageBitmap? {
        val cacheKey = "${app.key}/$sizePx"
        icons.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.Default) {
            runCatching {
                val info = launcherApps.resolveActivity(Intent().setComponent(app.component), app.user)
                    ?: return@runCatching null
                val drawable = info.getIcon(context.resources.displayMetrics.densityDpi)
                IconRenderer.render(drawable, sizePx, density).asImageBitmap()
            }.getOrNull()?.also { icons.put(cacheKey, it) }
        }
    }

    override fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean {
        val options = if (sourceBounds != null && !sourceBounds.isEmpty) {
            ActivityOptions.makeClipRevealAnimation(
                view,
                sourceBounds.left,
                sourceBounds.top,
                sourceBounds.width(),
                sourceBounds.height(),
            )
        } else {
            ActivityOptions.makeBasic()
        }
        return runCatching {
            launcherApps.startMainActivity(app.component, app.user, sourceBounds, options.toBundle())
        }.isSuccess
    }

    /**
     * Picks sensible dock apps on first run: the handlers of "call", "message", "browse" and
     * "take a photo", then whatever comes first alphabetically to fill the remaining slots.
     */
    override fun defaultDock(apps: List<AppEntry>, slots: Int): List<AppEntry> {
        val packageManager = context.packageManager
        val probes = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
        )
        val picked = LinkedHashMap<String, AppEntry>()
        for (probe in probes) {
            val handler = packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName ?: continue
            val entry = apps.firstOrNull { it.packageName == handler } ?: continue
            picked.putIfAbsent(entry.key, entry)
        }
        for (app in apps) {
            if (picked.size >= slots) break
            picked.putIfAbsent(app.key, app)
        }
        return picked.values.take(slots)
    }

    private companion object {
        const val ICON_CACHE_ENTRIES = 256
    }
}
