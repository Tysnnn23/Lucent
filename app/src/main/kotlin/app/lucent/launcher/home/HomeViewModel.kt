package app.lucent.launcher.home

import android.app.Application
import android.graphics.Rect
import android.net.Uri
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lucent.launcher.LucentApp
import app.lucent.launcher.apps.AppEntry
import app.lucent.launcher.apps.AppSearch
import app.lucent.launcher.apps.AppSource
import app.lucent.launcher.apps.suggestedApps
import app.lucent.launcher.calendar.Agenda
import app.lucent.launcher.calendar.AgendaState
import app.lucent.launcher.calendar.EventSource
import app.lucent.launcher.data.LayoutStore
import app.lucent.launcher.data.LucentSettings
import app.lucent.launcher.data.SettingsStore
import app.lucent.launcher.data.UsageStore
import app.lucent.launcher.migration.ForeignLayout
import app.lucent.launcher.migration.ForeignRead
import app.lucent.launcher.migration.LauncherLayoutSource
import app.lucent.launcher.wallpaper.Wallpaper
import app.lucent.launcher.wallpaper.WallpaperStore
import app.lucent.launcher.weather.OpenMeteo
import app.lucent.launcher.weather.Position
import app.lucent.launcher.weather.PositionSource
import app.lucent.launcher.weather.PositionStatus
import app.lucent.launcher.weather.WeatherPlace
import app.lucent.launcher.weather.WeatherReport
import app.lucent.launcher.weather.WeatherSource
import app.lucent.launcher.widgets.AppWidgets
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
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

    private val layouts = LayoutStore(application)

    /** The arrangement as the user made it; null until the first app list has arrived. */
    private val arrangement = MutableStateFlow<HomeLayout?>(null)
    private val pageShape = MutableStateFlow(DEFAULT_PAGE_SHAPE)
    private val history = History<HomeLayout>()
    private val mutableHistoryState = MutableStateFlow(HistoryState())
    private var folderCounter = 0

    /** What the home screen shows: the arrangement, with no page holding more than fits. */
    val layout: StateFlow<HomeLayout> = combine(arrangement, pageShape) { layout, shape ->
        layout?.fitted(shape) ?: HomeLayout()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout())

    /** Whether there is something to undo or redo in the current editing session. */
    val historyState: StateFlow<HistoryState> = mutableHistoryState.asStateFlow()

    private val usage = UsageStore(application)
    private val searchIndex = MutableStateFlow(AppSearch(emptyList()))
    private val installed = MutableStateFlow(emptyList<AppEntry>())

    private val everyApp = MutableStateFlow(emptyList<AppEntry>())

    /** Every app Lucent shows, on the home screen or not, in alphabetical order. */
    val apps: StateFlow<List<AppEntry>> = installed.asStateFlow()

    /** Every installed app, those the user keeps out of sight included. */
    val allApps: StateFlow<List<AppEntry>> = everyApp.asStateFlow()

    /** Offered by search before anything is typed. */
    val suggestions: StateFlow<List<AppEntry>> = combine(installed, usage.launchCounts) { apps, counts ->
        suggestedApps(apps, counts)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The app library: every installed app on its shelf. */
    val library: StateFlow<List<LibrarySection>> = combine(installed, usage.launchCounts) { apps, counts ->
        buildLibrary(apps, counts)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The widgets of other apps. */
    val appWidgets: AppWidgets = (application as LucentApp).appWidgets
    private val weatherSource: WeatherSource = (application as LucentApp).weatherSource
    private val mutableWeather = MutableStateFlow(WeatherState())
    private var weatherJob: Job? = null

    private val eventSource: EventSource = (application as LucentApp).eventSource
    private val mutableAgenda = MutableStateFlow(AgendaState())
    private var agendaJob: Job? = null

    /** What the calendar widget knows of the user's calendar. */
    val agenda: StateFlow<AgendaState> = mutableAgenda.asStateFlow()

    private val positionSource: PositionSource = (application as LucentApp).positionSource
    private val mutablePosition = MutableStateFlow(PositionStatus.Off)
    private var positionJob: Job? = null
    private var locatedAt = 0L

    /** Whether the weather follows the phone, and how the last look at where it is went. */
    val position: StateFlow<PositionStatus> = mutablePosition.asStateFlow()

    /** What the weather widget shows. */
    val weather: StateFlow<WeatherState> = mutableWeather.asStateFlow()

    private val launcherLayouts: LauncherLayoutSource = (application as LucentApp).launcherLayoutSource
    private val mutableTakeover = MutableStateFlow<TakeoverState>(TakeoverState.Idle)

    /** Where taking over the arrangement of the phone's own launcher stands. */
    val takeover: StateFlow<TakeoverState> = mutableTakeover.asStateFlow()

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
        viewModelScope.launch { persistLayout() }
    }

    /** In-memory first, so sliders stay at frame rate; disk writes are debounced. */
    fun update(transform: (LucentSettings) -> LucentSettings) = mutableSettings.update { it?.let(transform) }

    /** Writes pending changes immediately, e.g. when the activity stops. */
    fun flush() {
        val snapshot = mutableSettings.value ?: return
        val arranged = arrangement.value
        viewModelScope.launch {
            store.save(snapshot)
            if (arranged != null) layouts.save(arranged.toStored())
        }
    }

    fun refreshApps() {
        viewModelScope.launch {
            val all = repository.loadApps()
            // The settings may still be on their way from the disk at the very first call.
            val concealed = (mutableSettings.value ?: store.settings.first()).concealedApps
            // An app kept out of sight is, to everything below, an app that is not there.
            val apps = if (concealed.isEmpty()) all else all.filterNot { it.key in concealed }
            everyApp.value = all
            val saved = if (arrangement.value == null) layouts.load() else null
            val dock = if (arrangement.value == null && saved == null) {
                withContext(Dispatchers.Default) { repository.defaultDock(apps) }
            } else {
                emptyList()
            }
            // Read last, with nothing suspending after it: an edit made meanwhile is kept.
            val known = arrangement.value?.toStored() ?: saved
            val layout = if (known != null) reconcile(known, apps) else defaultHomeLayout(apps, dock)
            if (arrangement.value != null && arrangement.value != layout) {
                // Apps came or went: stepping back would bring back icons of apps that are gone.
                history.clear()
                publishHistory()
            }
            // Coming home asks for this every time; when nothing changed, nothing is rebuilt.
            if (installed.value != apps) {
                installed.value = apps
                // Search finds every app, including those taken off the home screen.
                searchIndex.value = AppSearch(apps)
            }
            if (arrangement.value == layout) return@launch
            arrangement.value = layout
        }
    }

    /**
     * Keeps the app [key] out of the pages, the dock, the app library and search, or lets it
     * back in; it then returns after the last icon, like an app just installed.
     */
    fun setConcealed(key: String, concealed: Boolean) {
        update { it.copy(concealedApps = if (concealed) it.concealedApps + key else it.concealedApps - key) }
        refreshApps()
    }

    /** How many columns and rows of icons a page has on this screen. */
    fun setPageShape(shape: PageShape) {
        pageShape.value = PageShape(shape.columns.coerceAtLeast(1), shape.rows.coerceAtLeast(1))
    }

    /**
     * Asks for the weather when a widget shows it and what is known has grown old; [force] asks
     * whatever is known. Without a town chosen, or without a weather widget, nothing is sent.
     */
    fun refreshWeather(force: Boolean = false) {
        val place = settings.value?.weatherPlace
        val known = mutableWeather.value
        if (place == null) {
            weatherJob?.cancel()
            mutableWeather.value = WeatherState()
            return
        }
        if (known.place != place) {
            // Another town: what was fetched for the previous one is not shown under its name.
            weatherJob?.cancel()
            mutableWeather.value = WeatherState(place)
        }
        val shownSomewhere = layout.value.bands.values.any { band -> band.any { it.kind == WidgetKind.Weather } }
        if (!shownSomewhere) return
        val current = mutableWeather.value.report
        if (!force && current != null && !current.isStale(System.currentTimeMillis())) return
        if (weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            val fahrenheit = OpenMeteo.usesFahrenheit(Locale.getDefault())
            // Offline, yesterday's weather said to be old beats an empty pane.
            val remembered = current ?: weatherSource.remembered(place, fahrenheit)
            if (remembered != null) {
                mutableWeather.value = WeatherState(place, remembered)
                if (!force && !remembered.isStale(System.currentTimeMillis())) return@launch
            }
            val fresh = weatherSource.fetch(place, fahrenheit)
            mutableWeather.value = WeatherState(place, fresh ?: remembered, failed = fresh == null)
        }
    }

    /**
     * Reads the coming week from the user's calendar, when they allow it and a calendar widget
     * is there to show it. Without either, nothing is read.
     */
    fun refreshAgenda() {
        val allowed = eventSource.allowed()
        val shownSomewhere = layout.value.bands.values.any { band -> band.any { it.kind == WidgetKind.Calendar } }
        if (!allowed || !shownSomewhere) {
            agendaJob?.cancel()
            mutableAgenda.value = AgendaState(allowed)
            return
        }
        if (agendaJob?.isActive == true) return
        agendaJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val events = eventSource.between(now, now + Agenda.DAYS_AHEAD * DAY_MILLIS)
            mutableAgenda.value = AgendaState(allowed = true, events = events)
        }
    }

    /** The town the weather is shown for from now on, picked by name: it no longer follows the phone. */
    fun setWeatherPlace(place: WeatherPlace) {
        positionJob?.cancel()
        mutablePosition.value = PositionStatus.Off
        update { it.copy(weatherPlace = place, weatherByPosition = false) }
        refreshWeather(force = true)
    }

    /** Whether the user lets Lucent know roughly where the phone is. */
    fun positionAllowed(): Boolean = positionSource.allowed()

    /** From now on the weather is for where the phone is; looked up at once. */
    fun followPosition() {
        update { it.copy(weatherByPosition = true) }
        refreshPosition(force = true)
    }

    /**
     * Looks where the phone is, when the weather follows it and a widget shows it: at most
     * every half hour unless [force]d, and only ever from the home screen in front. The
     * weather moves only when the phone has moved far enough for it to be another weather.
     */
    fun refreshPosition(force: Boolean = false) {
        val current = settings.value ?: return
        if (!current.weatherByPosition) {
            mutablePosition.value = PositionStatus.Off
            return
        }
        if (!positionSource.allowed()) {
            mutablePosition.value = PositionStatus.Failed
            return
        }
        val shownSomewhere = layout.value.bands.values.any { band -> band.any { it.kind == WidgetKind.Weather } }
        val now = System.currentTimeMillis()
        val recent = now >= locatedAt && now - locatedAt < WeatherReport.STALE_AFTER_MILLIS
        if (!force && (!shownSomewhere || recent)) return
        if (positionJob?.isActive == true) return
        mutablePosition.value = PositionStatus.Locating
        positionJob = viewModelScope.launch {
            val found = positionSource.locate()
            // The user may have picked a town by name while the phone was looking.
            if (settings.value?.weatherByPosition != true) return@launch
            if (found == null) {
                mutablePosition.value = PositionStatus.Failed
                return@launch
            }
            locatedAt = System.currentTimeMillis()
            mutablePosition.value = PositionStatus.Following
            if (Position.moved(settings.value?.weatherPlace, found)) {
                update { it.copy(weatherPlace = found) }
                refreshWeather(force = true)
            }
        }
    }

    /** Towns called [query]; null when the search could not be made. */
    suspend fun searchPlaces(query: String): List<WeatherPlace>? =
        weatherSource.search(query, Locale.getDefault().language)

    /** Adds a widget of [kind] to [page]; answers whether there was room for it. */
    fun addWidget(page: Int, kind: WidgetKind, size: WidgetSize): Boolean =
        place(page, HomeWidget(newWidgetId(), kind, size))

    /** Adds another app's widget, already bound as [appWidgetId], to [page]. */
    fun addAppWidget(page: Int, size: WidgetSize, appWidgetId: Int, provider: String): Boolean =
        place(page, HomeWidget(newWidgetId(), WidgetKind.App, size, appWidgetId, provider))

    /** Stacks a widget of [kind] in the place of the widget [onto]; false when that stack is full. */
    fun stackWidget(onto: String, kind: WidgetKind): Boolean =
        stack(onto, HomeWidget(newWidgetId(), kind, WidgetSize.Small))

    /** Stacks another app's widget, already bound as [appWidgetId], in the place of [onto]. */
    fun stackAppWidget(onto: String, appWidgetId: Int, provider: String): Boolean =
        stack(onto, HomeWidget(newWidgetId(), WidgetKind.App, WidgetSize.Small, appWidgetId, provider))

    private fun stack(onto: String, widget: HomeWidget): Boolean {
        val stacked = layout.value.stackWidget(onto, widget) ?: return false
        commitLayout(stacked)
        return true
    }

    private fun newWidgetId() = "w${System.currentTimeMillis().toString(36)}${folderCounter++}"

    private fun place(page: Int, widget: HomeWidget): Boolean {
        val added = layout.value.addWidget(page, widget, pageShape.value) ?: return false
        commitLayout(added)
        return true
    }

    fun removeWidget(id: String) = commitLayout(layout.value.removeWidget(id))

    /** Gives the widget [id] another size; answers whether its page had room for it. */
    fun resizeWidget(id: String, size: WidgetSize): Boolean {
        val resized = layout.value.resizeWidget(id, size, pageShape.value) ?: return false
        commitLayout(resized)
        return true
    }

    /**
     * Asks the phone's own launcher how its home screen is arranged, and works out what
     * Lucent's would become. Nothing changes until [applyTakeover].
     */
    fun readOtherLauncher() {
        if (mutableTakeover.value == TakeoverState.Reading) return
        mutableTakeover.value = TakeoverState.Reading
        viewModelScope.launch {
            mutableTakeover.value = when (val read = launcherLayouts.read()) {
                is ForeignRead.Layout -> {
                    val current = layout.value.toStored()
                    val apps = installed.value
                    val imported = ForeignLayout.arrange(read.launcher, read.items, apps, keep = current.widgets)
                    if (imported.apps == 0) {
                        TakeoverState.Unavailable
                    } else {
                        // Apps the user took off the home screen stay off, unless the other
                        // launcher shows them.
                        val stored = imported.stored.copy(hidden = current.hidden)
                        TakeoverState.Ready(imported, reconcile(stored, apps).fitted(pageShape.value))
                    }
                }

                is ForeignRead.Refused -> TakeoverState.Refused(read.launcher)

                ForeignRead.Unavailable -> TakeoverState.Unavailable
            }
        }
    }

    /** Arranges the home screen as previewed; one Undo brings back what was there. */
    fun applyTakeover(): Boolean {
        val ready = mutableTakeover.value as? TakeoverState.Ready ?: return false
        commitLayout(ready.preview)
        mutableTakeover.value = TakeoverState.Idle
        return true
    }

    fun dismissTakeover() {
        mutableTakeover.value = TakeoverState.Idle
    }

    /** Replaces the arrangement with [layout], an edit of what [HomeViewModel.layout] shows. */
    fun commitLayout(layout: HomeLayout) {
        val current = this.layout.value
        if (layout == current) return
        history.record(current)
        arrangement.value = layout
        publishHistory()
    }

    fun undo() {
        arrangement.value = history.undo(layout.value) ?: return
        publishHistory()
    }

    fun redo() {
        arrangement.value = history.redo(layout.value) ?: return
        publishHistory()
    }

    /** Leaving edit mode: pages left empty go, and so does the chance to undo. */
    fun endEditing() {
        arrangement.update { it?.withoutEmptyPages() }
        history.clear()
        publishHistory()
        // Nothing can be undone any more: widgets of other apps that were removed are given
        // back to the system.
        arrangement.value?.let { arranged ->
            val shown = arranged.bands.values.flatten().filter { it.kind == WidgetKind.App }.map { it.appWidgetId }
            appWidgets.releaseUnused(shown.toSet())
        }
    }

    /** Takes [app] off the home screen; it stays installed and stays in the app library. */
    fun removeFromHome(app: AppEntry) = arrangement.update { layout.value.hide(app.key).withoutEmptyPages() }

    /** Puts [app] back on the home screen, at the end of the last page. */
    fun addToHome(app: AppEntry) = arrangement.update { layout.value.show(app, pageShape.value) }

    fun renameFolder(id: String, name: String) = commitLayout(layout.value.renameFolder(id, name))

    /** Puts the apps of the folder [id] in [order]; false when that is the order they had. */
    fun reorderFolder(id: String, order: List<String>): Boolean {
        val reordered = layout.value.reorderFolder(id, order)
        if (reordered == layout.value) return false
        commitLayout(reordered)
        return true
    }

    /** An identity no folder of this layout has. */
    fun newFolderId(): String {
        val taken = layout.value.let {
            it.dock + it.items
        }.filterIsInstance<HomeItem.Folder>().mapTo(HashSet()) { it.id }
        var id: String
        do {
            id = "f${System.currentTimeMillis().toString(36)}${folderCounter++}"
        } while (id in taken)
        return id
    }

    private fun publishHistory() {
        mutableHistoryState.value = HistoryState(history.canUndo, history.canRedo)
    }

    /** The arrangement as it is, or is about to be, written to the store. */
    @VisibleForTesting
    internal fun arranged(): StoredLayout? = arrangement.value?.toStored()

    @OptIn(FlowPreview::class)
    private suspend fun persistLayout() {
        arrangement.filterNotNull().debounce(SAVE_DEBOUNCE_MILLIS).collect { layouts.save(it.toStored()) }
    }

    /** Apps matching [query], best first. Cheap enough to call on every keystroke. */
    fun search(query: String): List<AppEntry> = searchIndex.value.search(query)

    /** Starts [app] and remembers that it was opened, for search suggestions. */
    fun launch(app: AppEntry, view: View, sourceBounds: Rect?): Boolean {
        val started = repository.launch(app, view, sourceBounds)
        if (started) viewModelScope.launch { usage.recordLaunch(app.key) }
        return started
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
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L

        /** Six rows of four, until the screen says how many rows it really has. */
        val DEFAULT_PAGE_SHAPE = PageShape(columns = 4, rows = 6)
    }
}

data class HistoryState(val canUndo: Boolean = false, val canRedo: Boolean = false)
