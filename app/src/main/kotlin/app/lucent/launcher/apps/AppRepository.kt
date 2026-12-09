package app.lucent.launcher.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import app.lucent.launcher.R
import app.lucent.launcher.icons.IconPack
import app.lucent.launcher.icons.IconPackInfo
import app.lucent.launcher.icons.IconPacks
import app.lucent.launcher.icons.IconRenderer
import app.lucent.launcher.icons.IconStyle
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

    /** Icon of [sizePx] pixels in Lucent's silhouette and in [style], or null when the app has gone away. */
    suspend fun icon(app: AppEntry, sizePx: Int, density: Density, style: IconStyle = IconStyle()): RenderedIcon?

    /** The icon if it has already been rendered; never blocks. */
    fun cachedIcon(app: AppEntry, sizePx: Int, style: IconStyle = IconStyle()): RenderedIcon?

    /** The icon packs installed on the phone. */
    suspend fun iconPacks(): List<IconPackInfo> = emptyList()

    /**
     * Starts [app], fading its window in so that the caller can animate the opening itself.
     * [sourceBounds] (in window coordinates of [view]) tells the system where it came from.
     */
    fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean

    /** Sensible dock contents for a first run. */
    fun defaultDock(apps: List<AppEntry>, slots: Int = 4): List<AppEntry>

    /**
     * The actions [app] publishes for its icon's menu, most important first. Empty unless
     * Lucent is the home screen: the system shares shortcuts with nobody else.
     */
    suspend fun shortcuts(app: AppEntry, limit: Int = MAX_SHORTCUTS): List<AppShortcut>

    /** The small picture of [shortcut], or null when it has none. */
    suspend fun shortcutIcon(shortcut: AppShortcut, sizePx: Int): ImageBitmap? = null

    fun launchShortcut(shortcut: AppShortcut, view: View, sourceBounds: Rect?): Boolean

    /** Opens the system's page about [app]. */
    fun showAppInfo(app: AppEntry, view: View, sourceBounds: Rect?)

    /** False for apps that are part of the system and can only be disabled. */
    fun canUninstall(app: AppEntry): Boolean

    /** Hands [app] to the system's uninstaller, which asks the user to confirm. */
    fun requestUninstall(app: AppEntry, view: View)

    companion object {
        const val MAX_SHORTCUTS = 4
    }
}

/** A deep link an app offers from its icon. */
class AppShortcut(val id: String, val label: String, val app: AppEntry, internal val info: ShortcutInfo? = null)

/**
 * Access to installed apps through [LauncherApps], the API meant for launchers: it respects
 * profiles and needs no permission beyond the manifest's launcher-intent query.
 */
class AppRepository(private val context: Context) : AppSource {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val icons = LruCache<String, RenderedIcon>(ICON_CACHE_ENTRIES)
    private val packs = IconPacks(context)
    private val packLock = Any()

    /** The pack last asked for, read once: a pack's list runs to thousands of entries. */
    private var loadedPack: Pair<String, IconPack?>? = null

    private fun pack(packageName: String): IconPack? = synchronized(packLock) {
        loadedPack?.takeIf { it.first == packageName }?.let { return it.second }
        packs.load(packageName).also { loadedPack = packageName to it }
    }

    override suspend fun iconPacks(): List<IconPackInfo> = withContext(Dispatchers.IO) { packs.installed() }

    override suspend fun loadApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        launcherApps.getActivityList(null, Process.myUserHandle())
            .asSequence()
            .filter { it.componentName.packageName != context.packageName }
            .map {
                AppEntry(
                    component = it.componentName,
                    user = it.user,
                    label = it.label?.toString().orEmpty(),
                    installedAt = it.firstInstallTime,
                    category = AppCategories.fromSystem(it.applicationInfo.category),
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
            .toList()
    }

    override val changes: Flow<Unit> = callbackFlow {
        val callback = object : LauncherApps.Callback() {
            private fun changed() {
                // Updated apps may ship a new icon, and the change may be to the icon pack itself.
                icons.evictAll()
                synchronized(packLock) { loadedPack = null }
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
    override suspend fun icon(app: AppEntry, sizePx: Int, density: Density, style: IconStyle): RenderedIcon? {
        val cacheKey = cacheKey(app, sizePx, style)
        icons.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.Default) {
            runCatching {
                val info = launcherApps.resolveActivity(Intent().setComponent(app.component), app.user)
                    ?: return@runCatching null
                val dpi = context.resources.displayMetrics.densityDpi
                // Apps the pack has no picture for keep their own, in the same silhouette.
                val drawable = style.pack?.let { pack(it)?.drawable(app.component, dpi) } ?: info.getIcon(dpi)
                val rendered = IconRenderer.render(drawable, sizePx, density, style)
                val software = rendered.bitmap
                val hardware = software.copy(Bitmap.Config.HARDWARE, false)
                if (hardware != null) software.recycle()
                RenderedIcon((hardware ?: software).asImageBitmap(), Color(rendered.color))
            }.getOrNull()?.also { icons.put(cacheKey, it) }
        }
    }

    override fun cachedIcon(app: AppEntry, sizePx: Int, style: IconStyle): RenderedIcon? =
        icons.get(cacheKey(app, sizePx, style))

    private fun cacheKey(app: AppEntry, sizePx: Int, style: IconStyle) = "${app.key}/$sizePx/${style.cacheKey}"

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

    override suspend fun shortcuts(app: AppEntry, limit: Int): List<AppShortcut> = withContext(Dispatchers.IO) {
        runCatching {
            if (!launcherApps.hasShortcutHostPermission()) return@runCatching emptyList()
            val query = LauncherApps.ShortcutQuery()
                .setPackage(app.packageName)
                .setActivity(app.component)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
                )
            launcherApps.getShortcuts(query, app.user).orEmpty()
                .filter { it.isEnabled }
                // The app's own fixed actions first, then what it ranks highest.
                .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
                .take(limit)
                .map { AppShortcut(it.id, (it.shortLabel ?: it.longLabel)?.toString().orEmpty(), app, it) }
        }.getOrDefault(emptyList())
    }

    override suspend fun shortcutIcon(shortcut: AppShortcut, sizePx: Int): ImageBitmap? =
        withContext(Dispatchers.Default) {
            runCatching {
                val info = shortcut.info ?: return@runCatching null
                launcherApps.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)
                    ?.toBitmap(sizePx, sizePx)
                    ?.asImageBitmap()
            }.getOrNull()
        }

    override fun launchShortcut(shortcut: AppShortcut, view: View, sourceBounds: Rect?): Boolean {
        val info = shortcut.info ?: return false
        val options = ActivityOptions.makeCustomAnimation(view.context, R.anim.app_enter, R.anim.home_hold)
        return runCatching { launcherApps.startShortcut(info, sourceBounds, options.toBundle()) }.isSuccess
    }

    override fun showAppInfo(app: AppEntry, view: View, sourceBounds: Rect?) {
        runCatching { launcherApps.startAppDetailsActivity(app.component, app.user, sourceBounds, null) }
    }

    override fun canUninstall(app: AppEntry): Boolean = runCatching {
        val info = launcherApps.getApplicationInfo(app.packageName, 0, app.user)
        info != null && info.flags and ApplicationInfo.FLAG_SYSTEM == 0
    }.getOrDefault(false)

    override fun requestUninstall(app: AppEntry, view: View) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { view.context.startActivity(intent) }
    }

    private companion object {
        const val ICON_CACHE_ENTRIES = 512
    }
}
