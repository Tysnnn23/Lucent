package app.lucent.launcher.home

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

/** Owns what the home screen shows: the user's settings, their apps and their wallpaper. */
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    val repository: AppSource = (application as LucentApp).appSource
    private val store = SettingsStore(application)
    private val wallpapers = WallpaperStore(application)

    private val mutableSettings = MutableStateFlow<LucentSettings?>(null)

    /** Null until the stored settings have been read, so nothing is ever drawn with defaults. */
    val settings: StateFlow<LucentSettings?> = mutableSettings.asStateFlow()

    private val mutableLayout = MutableStateFlow(HomeLayout())
    val layout: StateFlow<HomeLayout> = mutableLayout.asStateFlow()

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
        // Installs, removals and updates reach the home screen without a restart.
        viewModelScope.launch { repository.changes.collect { refreshApps() } }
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
            mutableLayout.value = defaultHomeLayout(apps, dock)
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
