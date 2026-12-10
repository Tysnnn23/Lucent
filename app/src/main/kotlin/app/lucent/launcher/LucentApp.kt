package app.lucent.launcher

import android.app.Application
import app.lucent.launcher.apps.AppRepository
import app.lucent.launcher.apps.AppSource
import app.lucent.launcher.calendar.EventSource
import app.lucent.launcher.calendar.SystemEventSource
import app.lucent.launcher.migration.LauncherLayoutSource
import app.lucent.launcher.migration.SystemLauncherLayoutSource
import app.lucent.launcher.weather.OpenMeteoSource
import app.lucent.launcher.weather.PositionSource
import app.lucent.launcher.weather.SystemPositionSource
import app.lucent.launcher.weather.WeatherSource
import app.lucent.launcher.widgets.AppWidgets

open class LucentApp : Application() {
    /** Process-wide app source. Created lazily so tests can substitute their own. */
    val appSource: AppSource by lazy { createAppSource() }

    /** The widgets of other apps; one host for the whole process. */
    val appWidgets: AppWidgets by lazy { AppWidgets(this) }

    /** Where the weather widget gets its weather. */
    val weatherSource: WeatherSource by lazy { createWeatherSource() }

    /** Where the calendar widget reads the user's events, once allowed to. */
    val eventSource: EventSource by lazy { createEventSource() }

    /** Where the phone is, for the weather, once the user asks for the weather to follow them. */
    val positionSource: PositionSource by lazy { createPositionSource() }

    /** The home screen of the launcher the phone came with, for taking its arrangement over. */
    val launcherLayoutSource: LauncherLayoutSource by lazy { createLauncherLayoutSource() }

    protected open fun createAppSource(): AppSource = AppRepository(this)

    protected open fun createLauncherLayoutSource(): LauncherLayoutSource = SystemLauncherLayoutSource(this)

    protected open fun createPositionSource(): PositionSource = SystemPositionSource(this)

    protected open fun createEventSource(): EventSource = SystemEventSource(this)

    protected open fun createWeatherSource(): WeatherSource = OpenMeteoSource(this)
}
