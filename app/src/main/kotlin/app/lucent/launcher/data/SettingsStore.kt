package app.lucent.launcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lucent.launcher.glass.GlassSettings
import app.lucent.launcher.glass.QualityMode
import app.lucent.launcher.icons.IconMode
import app.lucent.launcher.icons.IconStyle
import app.lucent.launcher.wallpaper.Wallpaper
import app.lucent.launcher.weather.WeatherPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Everything the user can change, as one immutable value. */
data class LucentSettings(
    val glass: GlassSettings = GlassSettings(),
    val wallpaper: Wallpaper = Wallpaper.Default,
    val motion: MotionSettings = MotionSettings(),
    val grid: GridSettings = GridSettings(),
    val icons: IconStyle = IconStyle(),
    /** The town the weather widget shows; none until the user picks one. */
    val weatherPlace: WeatherPlace? = null,
    /** The weather follows where the phone is, instead of staying on a town picked by name. */
    val weatherByPosition: Boolean = false,
    /** Counts of waiting notifications on icons; needs an access only the user can give. */
    val showBadges: Boolean = false,
    /** Apps kept out of the pages, the app library and search, by key. They stay installed. */
    val concealedApps: Set<String> = emptySet(),
    /** A diagnostic overlay; off unless asked for. */
    val showFrameMeter: Boolean = false,
    /** The first-run setup was gone through, or skipped; it is shown again only when asked for. */
    val onboardingDone: Boolean = false,
)

/** How the pages are laid out. */
data class GridSettings(
    val columns: Int = MIN_COLUMNS,
    val iconSize: IconScale = IconScale.Medium,
    /** Captions under the icons of the pages. */
    val showLabels: Boolean = true,
) {
    companion object {
        const val MIN_COLUMNS = 4
        const val MAX_COLUMNS = 5
    }
}

/** The sizes icons come in on the pages and in the dock. */
enum class IconScale(val dp: Int) {
    Small(52),
    Medium(60),
    Large(68),
}

/** Movement that is there for pleasure only, and can therefore be turned off. */
data class MotionSettings(
    /** The wallpaper drifts against the pages as they turn. */
    val parallax: Boolean = true,
    /** Reflections on the glass follow how the phone is tilted. */
    val tiltReflections: Boolean = true,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Persists [LucentSettings] locally. The settings themselves never leave the device. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    val settings: Flow<LucentSettings> = store.data.map { prefs ->
        LucentSettings(
            glass = GlassSettings(
                transparency = (prefs[Keys.TRANSPARENCY] ?: GlassSettings.DEFAULT_TRANSPARENCY).coerceIn(0f, 1f),
                reduceTransparency = prefs[Keys.REDUCE_TRANSPARENCY] ?: false,
                qualityMode = prefs[Keys.QUALITY_MODE]?.let(::qualityModeNamed) ?: QualityMode.Auto,
            ),
            wallpaper = Wallpaper.fromId(prefs[Keys.WALLPAPER]),
            grid = GridSettings(
                columns = (prefs[Keys.GRID_COLUMNS] ?: GridSettings.MIN_COLUMNS)
                    .coerceIn(GridSettings.MIN_COLUMNS, GridSettings.MAX_COLUMNS),
                iconSize = prefs[Keys.ICON_SCALE]
                    ?.let { name -> IconScale.entries.firstOrNull { it.name == name } }
                    ?: IconScale.Medium,
                showLabels = prefs[Keys.SHOW_LABELS] ?: true,
            ),
            icons = IconStyle(
                mode = prefs[Keys.ICON_MODE]
                    ?.let { name -> IconMode.entries.firstOrNull { it.name == name } }
                    ?: IconMode.Light,
                tintHue = (prefs[Keys.ICON_TINT_HUE] ?: IconStyle.DEFAULT_TINT_HUE).coerceIn(0f, 360f),
                pack = prefs[Keys.ICON_PACK]?.takeIf { it.isNotEmpty() },
            ),
            motion = MotionSettings(
                parallax = prefs[Keys.PARALLAX] ?: true,
                tiltReflections = prefs[Keys.TILT_REFLECTIONS] ?: true,
            ),
            weatherPlace = WeatherPlace.decode(prefs[Keys.WEATHER_PLACE]),
            weatherByPosition = prefs[Keys.WEATHER_BY_POSITION] ?: false,
            showBadges = prefs[Keys.SHOW_BADGES] ?: false,
            concealedApps = prefs[Keys.CONCEALED_APPS].orEmpty(),
            showFrameMeter = prefs[Keys.SHOW_FRAME_METER] ?: false,
            onboardingDone = prefs[Keys.ONBOARDING_DONE] ?: false,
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
            prefs[Keys.GRID_COLUMNS] = settings.grid.columns
            prefs[Keys.ICON_SCALE] = settings.grid.iconSize.name
            prefs[Keys.SHOW_LABELS] = settings.grid.showLabels
            prefs[Keys.ICON_MODE] = settings.icons.mode.name
            prefs[Keys.ICON_TINT_HUE] = settings.icons.tintHue
            prefs[Keys.ICON_PACK] = settings.icons.pack.orEmpty()
            prefs[Keys.PARALLAX] = settings.motion.parallax
            prefs[Keys.TILT_REFLECTIONS] = settings.motion.tiltReflections
            prefs[Keys.WEATHER_PLACE] = settings.weatherPlace?.encode().orEmpty()
            prefs[Keys.WEATHER_BY_POSITION] = settings.weatherByPosition
            prefs[Keys.SHOW_BADGES] = settings.showBadges
            prefs[Keys.CONCEALED_APPS] = settings.concealedApps
            prefs[Keys.SHOW_FRAME_METER] = settings.showFrameMeter
            prefs[Keys.ONBOARDING_DONE] = settings.onboardingDone
        }
        Unit
    }

    private object Keys {
        val TRANSPARENCY = floatPreferencesKey("glass_transparency")
        val REDUCE_TRANSPARENCY = booleanPreferencesKey("glass_reduce_transparency")
        val QUALITY_MODE = stringPreferencesKey("glass_quality_mode")
        val WALLPAPER = stringPreferencesKey("wallpaper")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val ICON_SCALE = stringPreferencesKey("grid_icon_scale")
        val SHOW_LABELS = booleanPreferencesKey("grid_show_labels")
        val ICON_MODE = stringPreferencesKey("icon_mode")
        val ICON_TINT_HUE = floatPreferencesKey("icon_tint_hue")
        val ICON_PACK = stringPreferencesKey("icon_pack")
        val PARALLAX = booleanPreferencesKey("motion_parallax")
        val TILT_REFLECTIONS = booleanPreferencesKey("motion_tilt_reflections")
        val WEATHER_PLACE = stringPreferencesKey("weather_place")
        val SHOW_BADGES = booleanPreferencesKey("notification_badges")
        val SHOW_FRAME_METER = booleanPreferencesKey("frame_meter")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val WEATHER_BY_POSITION = booleanPreferencesKey("weather_by_position")
        val CONCEALED_APPS = stringSetPreferencesKey("concealed_apps")
    }
}

/** The mode stored under [name]. The lighter tier went by another name in earlier versions. */
private fun qualityModeNamed(name: String): QualityMode? =
    if (name == LEGACY_LITE) QualityMode.Lite else QualityMode.entries.firstOrNull { it.name == name }

private const val LEGACY_LITE = "NoRefraction"
