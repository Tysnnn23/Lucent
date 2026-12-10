package app.lucent.launcher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Process
import android.util.SizeF

/**
 * A widget another app offers.
 *
 * @param key what a placed widget remembers its provider by.
 * @param minWidthDp the least width and height its maker says it needs.
 */
class WidgetProvider(
    val key: String,
    val label: String,
    val appLabel: String,
    val minWidthDp: Int,
    val minHeightDp: Int,
    internal val info: AppWidgetProviderInfo,
)

/** What comes of asking the system to bind a widget. */
enum class BindOutcome {
    /** Bound: the widget can be shown, after its own set-up screen if it has one. */
    Bound,

    /** The system wants to ask the user first; [AppWidgets.bindIntent] is how. */
    AskUser,
}

/**
 * The widgets of other apps on Lucent's home screen. The system draws them; Lucent gives each
 * a place and a pane of glass. Nothing here needs a permission: the first widget of an app
 * makes the system ask the user whether Lucent may show that app's widgets.
 */
class AppWidgets(context: Context) {
    private val context = context.applicationContext
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(this.context)
    private val host = AppWidgetHost(this.context, HOST_ID)

    /** False on the rare device without widgets at all: nothing is offered there. */
    val available: Boolean get() = manager != null

    /** Widgets are kept up to date only while the home screen is in front. */
    fun startListening() {
        runCatching { host.startListening() }
    }

    fun stopListening() {
        runCatching { host.stopListening() }
    }

    /** Every widget on offer, by app then by name. */
    fun providers(): List<WidgetProvider> {
        val manager = manager ?: return emptyList()
        val packages = context.packageManager
        val density = context.resources.displayMetrics.density
        return manager.getInstalledProvidersForProfile(Process.myUserHandle())
            .map { info ->
                val app = runCatching {
                    packages.getApplicationLabel(packages.getApplicationInfo(info.provider.packageName, 0)).toString()
                }.getOrDefault(info.provider.packageName)
                WidgetProvider(
                    key = info.provider.flattenToString(),
                    label = runCatching { info.loadLabel(packages) }.getOrNull().orEmpty().ifEmpty { app },
                    appLabel = app,
                    minWidthDp = (info.minWidth / density).toInt(),
                    minHeightDp = (info.minHeight / density).toInt(),
                    info = info,
                )
            }
            .sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }

    /**
     * The picture a widget's maker gives of it, no larger than [maxPx] either way; its app's
     * icon when there is none, null when even that cannot be had. Slow: not for the main thread.
     */
    fun preview(provider: WidgetProvider, maxPx: Int): Bitmap? {
        val dpi = context.resources.displayMetrics.densityDpi
        val drawable = runCatching { provider.info.loadPreviewImage(context, dpi) }.getOrNull()
            ?: runCatching { provider.info.loadIcon(context, dpi) }.getOrNull()
            ?: return null
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxPx
        val scale = minOf(1f, maxPx.toFloat() / maxOf(width, height))
        return runCatching {
            val bitmap = Bitmap.createBitmap(
                (width * scale).toInt().coerceAtLeast(1),
                (height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            bitmap
        }.getOrNull()
    }

    /** A new id for a widget about to be placed; give it back with [release] if it is not. */
    fun allocate(): Int = host.allocateAppWidgetId()

    fun release(id: Int) {
        runCatching { host.deleteAppWidgetId(id) }
    }

    /** Binds [id] to [provider] if the user has already allowed Lucent to show that app's widgets. */
    fun bind(id: Int, provider: WidgetProvider): BindOutcome {
        val profile = profile(provider)
        val bound = runCatching {
            if (profile == Process.myUserHandle()) {
                manager?.bindAppWidgetIdIfAllowed(id, provider.info.provider, null) == true
            } else {
                // A widget of an app in another profile (a work profile) is bound there.
                manager?.bindAppWidgetIdIfAllowed(id, profile, provider.info.provider, null) == true
            }
        }.getOrDefault(false)
        return if (bound) BindOutcome.Bound else BindOutcome.AskUser
    }

    /** The system's question to the user: may Lucent show this widget? */
    fun bindIntent(id: Int, provider: WidgetProvider): Intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.info.provider)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, profile(provider))

    private fun profile(provider: WidgetProvider) =
        runCatching { provider.info.profile }.getOrNull() ?: Process.myUserHandle()

    /** True when the widget has a screen of its own that must be gone through before it shows anything. */
    fun needsSetup(provider: WidgetProvider): Boolean {
        if (provider.info.configure == null) return false
        val optional = provider.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        return !optional
    }

    /** Opens the widget's own set-up screen; its answer arrives in the activity under [requestCode]. */
    fun startSetup(activity: Activity, id: Int, requestCode: Int): Boolean = runCatching {
        host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)
    }.isSuccess

    /** The live view of the widget [id], or null when the system no longer knows it. */
    fun createView(context: Context, id: Int): AppWidgetHostView? {
        val info = manager?.getAppWidgetInfo(id) ?: return null
        return runCatching { host.createView(context, id, info) }.getOrNull()
    }

    /** Tells the widget how much room it has, so that it can lay itself out for it. */
    fun resize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
        runCatching { view.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp))) }
    }

    /** Gives back every id the home screen no longer shows; [used] are those it does. */
    fun releaseUnused(used: Set<Int>) {
        val ids = runCatching { host.appWidgetIds }.getOrNull() ?: return
        ids.filter { it !in used }.forEach(::release)
    }

    /** Whether the provider behind [key] is still installed. */
    fun provider(key: String): WidgetProvider? = providers().firstOrNull { it.key == key }

    private companion object {
        /** Lucent's host among the hosts of the device; any constant will do. */
        const val HOST_ID = 0x4C75
    }
}
