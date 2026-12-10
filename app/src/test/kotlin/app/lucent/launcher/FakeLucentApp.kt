package app.lucent.launcher

import android.content.ComponentName
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Process
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppShortcut
import app.lucent.launcher.apps.AppSource
import app.lucent.launcher.calendar.CalendarEvent
import app.lucent.launcher.calendar.EventSource
import app.lucent.launcher.icons.IconPackInfo
import app.lucent.launcher.icons.IconRenderer
import app.lucent.launcher.icons.IconStyle
import app.lucent.launcher.icons.RenderedIcon
import app.lucent.launcher.migration.ForeignRead
import app.lucent.launcher.migration.LauncherLayoutSource
import app.lucent.launcher.weather.DayForecast
import app.lucent.launcher.weather.PositionSource
import app.lucent.launcher.weather.Sky
import app.lucent.launcher.weather.WeatherPlace
import app.lucent.launcher.weather.WeatherReport
import app.lucent.launcher.weather.WeatherSource
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Application used by JVM tests: seventy made-up apps with flat coloured adaptive icons. */
class FakeLucentApp : LucentApp() {
    override fun createAppSource(): AppSource = object : AppSource {
        private val names = listOf(
            "Agenda", "Appareil photo", "Banque", "Calculatrice", "Cartes", "Contacts", "Courriel", "Fichiers",
            "Galerie", "Horloge", "Lecteur", "Messages", "Météo", "Musique", "Navigateur", "Notes",
            "Podcasts", "Rappels", "Réglages", "Santé", "Téléphone", "Traduction", "Vidéos", "Voyages",
        )

        override val changes: Flow<Unit> = emptyFlow()

        override suspend fun loadApps(): List<AppEntry> = (0 until APP_COUNT).map { index ->
            val name = names[index % names.size] + if (index >= names.size) " ${index / names.size + 1}" else ""
            // The first few say when they were installed, as apps do on a phone.
            val installedAt = if (index < DATED_APPS) (index + 1) * 1_000L else 0L
            AppEntry(ComponentName("fake.app$index", "fake.app$index.Main"), Process.myUserHandle(), name, installedAt)
        }

        private val icons = HashMap<String, RenderedIcon>()

        override suspend fun icon(app: AppEntry, sizePx: Int, density: Density, style: IconStyle): RenderedIcon =
            icons.getOrPut("${app.key}/$sizePx/${style.cacheKey}") {
                val hue = (app.packageName.hashCode().mod(360)).toFloat()
                val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.92f))
                val drawable = AdaptiveIconDrawable(ColorDrawable(color), ColorDrawable(0x33FFFFFF))
                val rendered = IconRenderer.render(drawable, sizePx, density, style)
                RenderedIcon(rendered.bitmap.asImageBitmap(), Color(rendered.color))
            }

        override fun cachedIcon(app: AppEntry, sizePx: Int, style: IconStyle): RenderedIcon? =
            icons["${app.key}/$sizePx/${style.cacheKey}"]

        override suspend fun iconPacks(): List<IconPackInfo> = iconPacks

        override fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean {
            launched += app
            return true
        }

        override fun defaultDock(apps: List<AppEntry>, slots: Int): List<AppEntry> = apps.take(slots)

        override suspend fun shortcuts(app: AppEntry, limit: Int): List<AppShortcut> =
            listOf(AppShortcut("new", "Nouveau", app), AppShortcut("recent", "Récents", app)).take(limit)

        override fun launchShortcut(shortcut: AppShortcut, view: View, sourceBounds: Rect?): Boolean {
            shortcutsLaunched += shortcut.id
            return true
        }

        override fun showAppInfo(app: AppEntry, view: View, sourceBounds: Rect?) {
            infoShown += app
        }

        // Every third app plays the part of a system app.
        override fun canUninstall(app: AppEntry): Boolean = app.packageName.removePrefix("fake.app").toInt() % 3 != 0

        override fun requestUninstall(app: AppEntry, view: View) {
            uninstallRequested += app
        }
    }

    /** A weather service that knows one town, and can be taken offline. */
    override fun createWeatherSource(): WeatherSource = object : WeatherSource {
        override suspend fun search(query: String, language: String): List<WeatherPlace>? {
            if (!weatherOnline) return null
            return if (query.startsWith("ly", ignoreCase = true)) listOf(LYON, LYON_ELSEWHERE) else emptyList()
        }

        override suspend fun fetch(place: WeatherPlace, fahrenheit: Boolean): WeatherReport? {
            weatherFetches += place
            if (!weatherOnline) return null
            val today = LocalDate.now()
            val skies = listOf(Sky.Rain, Sky.Showers, Sky.PartlyCloudy, Sky.Clear, Sky.Snow)
            return WeatherReport(
                temperature = 4,
                sky = Sky.Rain,
                isDay = true,
                days = skies.mapIndexed { index, sky ->
                    DayForecast(
                        today.plusDays(index.toLong()),
                        sky,
                        index,
                        6 + index,
                    )
                },
                fahrenheit = fahrenheit,
                fetchedAt = System.currentTimeMillis(),
            )
        }

        override suspend fun remembered(place: WeatherPlace, fahrenheit: Boolean): WeatherReport? = null
    }

    /** A calendar that holds what a test puts in it, once the test lets it be read. */
    override fun createEventSource(): EventSource = object : EventSource {
        override fun allowed(): Boolean = calendarAllowed

        override suspend fun between(from: Long, to: Long): List<CalendarEvent> =
            if (calendarAllowed) calendarEvents.filter { it.end > from && it.start < to } else emptyList()
    }

    /** A phone that is where a test says it is, once the test lets that be known. */
    override fun createPositionSource(): PositionSource = object : PositionSource {
        override fun allowed(): Boolean = positionAllowed

        override suspend fun locate(): WeatherPlace? = if (positionAllowed) position else null
    }

    /** The launcher the phone came with, as a test describes it. */
    override fun createLauncherLayoutSource(): LauncherLayoutSource = object : LauncherLayoutSource {
        override suspend fun read(): ForeignRead = otherLauncher
    }

    companion object {
        var otherLauncher: ForeignRead = ForeignRead.Unavailable
        var positionAllowed = false
        var position: WeatherPlace? = null
        var calendarAllowed = false
        var calendarEvents = emptyList<CalendarEvent>()
        val LYON = WeatherPlace("Lyon", "Auvergne-Rhône-Alpes, France", 45.74906, 4.84789)
        val LYON_ELSEWHERE = WeatherPlace("Lyon", "Mississippi, États-Unis", 34.21789, -90.54204)
        var weatherOnline = true
        val weatherFetches = mutableListOf<WeatherPlace>()

        private const val APP_COUNT = 70
        private const val DATED_APPS = 6

        /**
         * Static on purpose: androidx caches its view-model factory per process, so a second
         * test in the same JVM may be served by the first test's application instance.
         */
        val launched = mutableListOf<AppEntry>()
        var iconPacks = emptyList<IconPackInfo>()
        val shortcutsLaunched = mutableListOf<String>()
        val infoShown = mutableListOf<AppEntry>()
        val uninstallRequested = mutableListOf<AppEntry>()
    }
}
