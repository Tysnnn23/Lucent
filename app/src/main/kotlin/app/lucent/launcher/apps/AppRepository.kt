package app.lucent.launcher.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.MediaStore
import android.util.LruCache
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import app.lucent.launcher.R
import app.lucent.launcher.icons.IconRenderer
import app.lucent.launcher.icons.RenderedIcon
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** Where the home screen gets its apps from. An interface so tests can supply a fixed set. */
interface AppSource {
    suspend fun loadApps(): List<AppEntry>

    /** Emits whenever apps are installed, removed, updated or become (un)available. */
    val changes: Flow<Unit>

    /** Icon of [sizePx] pixels in Lucent's silhouette, or null when the app has gone away. */
    suspend fun icon(app: AppEntry, sizePx: Int, density: Density): RenderedIcon?

    /** The icon if it has already been rendered; never blocks. */
    fun cachedIcon(app: AppEntry, sizePx: Int): RenderedIcon?

    /**
     * Starts [app], fading its window in so that the caller can animate the opening itself.
     * [sourceBounds] (in window coordinates of [view]) tells the system where it came from.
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
    private val icons = LruCache<String, RenderedIcon>(ICON_CACHE_ENTRIES)

    override suspend fun loadApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        launcherApps.getActivityList(null, Process.myUserHandle())
            .asSequence()
            .filter { it.componentName.packageName != context.packageName }
            .map { AppEntry(it.componentName, it.user, it.label?.toString().orEmpty()) }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
            .toList()
    }

    override val changes: Flow<Unit> = callbackFlow {
        val callback = object : LauncherApps.Callback() {
            private fun changed() {
                // Updated apps may ship a new icon.
                icons.evictAll()
                trySend(Unit)
            }

            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed()

            override fun onPackageAdded(packageName: String, user: UserHandle) = changed()

            override fun onPackageChanged(packageName: String, user: UserHandle) = changed()

            override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) =
                changed()

            override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) =
                changed()
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { launcherApps.unregisterCallback(callback) }
    }.conflate()

    /**
     * Rendered off the main thread and cached. The bitmap is handed to the GPU straight away,
     * so the first frame that shows a page of new icons has no textures left to upload.
     */
    override suspend fun icon(app: AppEntry, sizePx: Int, density: Density): RenderedIcon? {
        val cacheKey = cacheKey(app, sizePx)
        icons.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.Default) {
            runCatching {
                val info = launcherApps.resolveActivity(Intent().setComponent(app.component), app.user)
                    ?: return@runCatching null
                val drawable = info.getIcon(context.resources.displayMetrics.densityDpi)
                val rendered = IconRenderer.render(drawable, sizePx, density)
                val software = rendered.bitmap
                val hardware = software.copy(Bitmap.Config.HARDWARE, false)
                if (hardware != null) software.recycle()
                RenderedIcon((hardware ?: software).asImageBitmap(), Color(rendered.color))
            }.getOrNull()?.also { icons.put(cacheKey, it) }
        }
    }

    override fun cachedIcon(app: AppEntry, sizePx: Int): RenderedIcon? = icons.get(cacheKey(app, sizePx))

    private fun cacheKey(app: AppEntry, sizePx: Int) = "${app.key}/$sizePx"

    override fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean {
        // A launcher without system privileges cannot animate another app's window itself.
        // The home screen plays the opening (a card growing out of the icon) and the window
        // is asked only to fade in over it.
        val options = ActivityOptions.makeCustomAnimation(view.context, R.anim.app_enter, R.anim.home_hold)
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
        const val ICON_CACHE_ENTRIES = 512
    }
}
