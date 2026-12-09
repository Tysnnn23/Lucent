package app.lucent.launcher.lab

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lucent.launcher.LucentApp
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppSource
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.data.SettingsStore
import app.lucent.launcher.wallpaper.Wallpaper
import app.lucent.launcher.wallpaper.WallpaperStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the phase-1 prototype shows: a dock, one page of icons and one folder, all filled with
 * the user's real apps so every tile actually launches something.
 */
data class LabLayout(
    val dock: List<AppEntry> = emptyList(),
    val grid: List<GridItem> = emptyList(),
    val folder: List<AppEntry> = emptyList(),
)

sealed interface GridItem {
    data class App(val entry: AppEntry) : GridItem

    data object Folder : GridItem
}

/** Deterministic placement of [apps] into the prototype screen. */
fun labLayout(
    apps: List<AppEntry>,
    dock: List<AppEntry>,
    gridCells: Int = 20,
    folderIndex: Int = 5,
    folderSize: Int = 9,
): LabLayout {
    val dockKeys = dock.mapTo(HashSet()) { it.key }
    val remaining = apps.filterNot { it.key in dockKeys }
    val gridApps = remaining.take(gridCells - 1)
    // Prefer apps that are not already on the page; reuse page apps only on sparse devices.
    val folder = remaining.drop(gridApps.size).take(folderSize).ifEmpty { gridApps.take(folderSize) }
    val grid = buildList<GridItem> {
        gridApps.forEach { add(GridItem.App(it)) }
        if (folder.isNotEmpty()) add(folderIndex.coerceIn(0, size), GridItem.Folder)
    }
    return LabLayout(dock = dock, grid = grid, folder = folder)
}

class LabViewModel(application: Application) : AndroidViewModel(application) {
    val repository: AppSource = (application as LucentApp).appSource
    private val store = SettingsStore(application)
    private val wallpapers = WallpaperStore(application)

    private val mutableSettings = MutableStateFlow<LucentSettings?>(null)

    /** Null until the stored settings have been read, so nothing is ever drawn with defaults. */
    val settings: StateFlow<LucentSettings?> = mutableSettings.asStateFlow()

    private val mutableLayout = MutableStateFlow(LabLayout())
    val layout: StateFlow<LabLayout> = mutableLayout.asStateFlow()

    private val mutableWallpaperImage = MutableStateFlow<ImageBitmap?>(null)
    val wallpaperImage: StateFlow<ImageBitmap?> = mutableWallpaperImage.asStateFlow()

    init {
        viewModelScope.launch {
            var loaded = store.settings.first()
            if (loaded.wallpaper is Wallpaper.Image) {
                val image = wallpapers.load()
                // A missing or unreadable file must not leave the user on a black screen.
                if (image == null) loaded = loaded.copy(wallpaper = Wallpaper.Default)
                mutableWallpaperImage.value = image
            }
            mutableSettings.value = loaded
            persistChanges()
        }
        refreshApps()
    }

    /** In-memory first, so sliders stay at frame rate; disk writes are debounced. */
    fun update(transform: (LucentSettings) -> LucentSettings) = mutableSettings.update { it?.let(transform) }

    /** Writes pending changes immediately, e.g. when the activity stops. */
    fun flush() {
        val snapshot = mutableSettings.value ?: return
        viewModelScope.launch { store.save(snapshot) }
    }

    fun refreshApps() {
        viewModelScope.launch {
            val apps = repository.loadApps()
            val dock = withContext(Dispatchers.Default) { repository.defaultDock(apps) }
            mutableLayout.value = labLayout(apps, dock)
        }
    }

    fun importWallpaper(uri: Uri) {
        viewModelScope.launch {
            if (!wallpapers.import(uri)) return@launch
            val image = wallpapers.load() ?: return@launch
            mutableWallpaperImage.value = image
            update { it.copy(wallpaper = Wallpaper.Image(System.currentTimeMillis())) }
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun persistChanges() {
        mutableSettings.filterNotNull().drop(1).debounce(SAVE_DEBOUNCE_MILLIS).collect { store.save(it) }
    }

    private companion object {
        const val SAVE_DEBOUNCE_MILLIS = 400L
    }
}
