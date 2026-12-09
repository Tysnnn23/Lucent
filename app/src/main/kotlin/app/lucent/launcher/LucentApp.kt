package app.lucent.launcher

import android.app.Application
import app.lucent.launcher.apps.AppRepository
import app.lucent.launcher.apps.AppSource
import app.lucent.launcher.weather.OpenMeteoSource
import app.lucent.launcher.weather.WeatherSource
import app.lucent.launcher.widgets.AppWidgets

open class LucentApp : Application() {
    /** Process-wide app source. Created lazily so tests can substitute their own. */
    val appSource: AppSource by lazy { createAppSource() }

    /** The widgets of other apps; one host for the whole process. */
    val appWidgets: AppWidgets by lazy { AppWidgets(this) }

    /** Where the weather widget gets its weather. */
    val weatherSource: WeatherSource by lazy { createWeatherSource() }

    protected open fun createAppSource(): AppSource = AppRepository(this)

    protected open fun createWeatherSource(): WeatherSource = OpenMeteoSource(this)
}
