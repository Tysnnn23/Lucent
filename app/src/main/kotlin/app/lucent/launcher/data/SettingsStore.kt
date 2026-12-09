package app.lucent.launcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lucent.launcher.glass.GlassSettings
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.wallpaper.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Everything the user can change, as one immutable value. */
data class LucentSettings(
    val glass: GlassSettings = GlassSettings(),
    val wallpaper: Wallpaper = Wallpaper.Default,
    val motion: MotionSettings = MotionSettings(),
    /** A diagnostic overlay; off unless asked for. */
    val showFrameMeter: Boolean = false,
    /** The user answered "not now" to becoming the home screen; do not ask again unprompted. */
    val homePromptDismissed: Boolean = false,
)

/** Movement that is there for pleasure only, and can therefore be turned off. */
data class MotionSettings(
    /** The wallpaper drifts against the pages as they turn. */
    val parallax: Boolean = true,
    /** Reflections on the glass follow how the phone is tilted. */
    val tiltReflections: Boolean = true,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Persists [LucentSettings] locally. Nothing here ever leaves the device. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    val settings: Flow<LucentSettings> = store.data.map { prefs ->
        LucentSettings(
            glass = GlassSettings(
                transparency = (prefs[Keys.TRANSPARENCY] ?: GlassSettings.DEFAULT_TRANSPARENCY).coerceIn(0f, 1f),
                reduceTransparency = prefs[Keys.REDUCE_TRANSPARENCY] ?: false,
                qualityMode = prefs[Keys.QUALITY_MODE]
                    ?.let { name -> QualityMode.entries.firstOrNull { it.name == name } }
                    ?: QualityMode.Auto,
            ),
            wallpaper = Wallpaper.fromId(prefs[Keys.WALLPAPER]),
            motion = MotionSettings(
                parallax = prefs[Keys.PARALLAX] ?: true,
                tiltReflections = prefs[Keys.TILT_REFLECTIONS] ?: true,
            ),
            showFrameMeter = prefs[Keys.SHOW_FRAME_METER] ?: false,
            homePromptDismissed = prefs[Keys.HOME_PROMPT_DISMISSED] ?: false,
        )
    }

    suspend fun save(settings: LucentSettings) = withContext(Dispatchers.IO) {
        // Off the caller's thread on purpose: DataStore runs the edit in the caller's context,
        // and a write must never wait for the main thread to be free.
        store.edit { prefs ->
            prefs[Keys.TRANSPARENCY] = settings.glass.transparency
            prefs[Keys.REDUCE_TRANSPARENCY] = settings.glass.reduceTransparency
            prefs[Keys.QUALITY_MODE] = settings.glass.qualityMode.name
            prefs[Keys.WALLPAPER] = settings.wallpaper.id
            prefs[Keys.PARALLAX] = settings.motion.parallax
            prefs[Keys.TILT_REFLECTIONS] = settings.motion.tiltReflections
            prefs[Keys.SHOW_FRAME_METER] = settings.showFrameMeter
            prefs[Keys.HOME_PROMPT_DISMISSED] = settings.homePromptDismissed
        }
        Unit
    }

    private object Keys {
        val TRANSPARENCY = floatPreferencesKey("glass_transparency")
        val REDUCE_TRANSPARENCY = booleanPreferencesKey("glass_reduce_transparency")
        val QUALITY_MODE = stringPreferencesKey("glass_quality_mode")
        val WALLPAPER = stringPreferencesKey("wallpaper")
        val PARALLAX = booleanPreferencesKey("motion_parallax")
        val TILT_REFLECTIONS = booleanPreferencesKey("motion_tilt_reflections")
        val SHOW_FRAME_METER = booleanPreferencesKey("frame_meter")
        val HOME_PROMPT_DISMISSED = booleanPreferencesKey("home_prompt_dismissed")
    }
}
