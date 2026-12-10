package app.lucent.launcher.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A widget as another app would declare it. */
internal fun fakeWidget(context: Context, name: String, widthDp: Int, heightDp: Int, setup: Boolean = false) =
    AppWidgetProviderInfo().apply {
        val density = context.resources.displayMetrics.density
        provider = ComponentName("fake.widgets", "fake.widgets.$name")
        minWidth = (widthDp * density).toInt()
        minHeight = (heightDp * density).toInt()
        if (setup) configure = ComponentName("fake.widgets", "fake.widgets.${name}Setup")
        val declared = ActivityInfo().apply {
            packageName = "fake.widgets"
            this.name = "fake.widgets.$name"
            nonLocalizedLabel = name
            applicationInfo = ApplicationInfo().apply {
                packageName = "fake.widgets"
                uid = Process.myUid()
            }
        }
        // Filled in by the system on a phone; not part of the public API, hence by name here.
        AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, declared)
    }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppWidgetsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val system = shadowOf(AppWidgetManager.getInstance(context))

    @Test
    fun `a widget is shown by the picture its maker gives of it, kept small`() {
        // A widget of this very app, so that its picture can be read as a phone would read it.
        val ours = fakeWidget(context, "Ours", 250, 110).apply {
            provider = ComponentName(context.packageName, "fake.Ours")
            previewImage = app.lucent.launcher.R.drawable.ic_launcher_foreground
        }
        system.addInstalledProvidersForProfile(Process.myUserHandle(), ours)
        val widgets = AppWidgets(context)
        val picture = widgets.preview(widgets.providers().first { it.key == ours.provider.flattenToString() }, 64)!!
        assertTrue("no larger than asked", maxOf(picture.width, picture.height) <= 64)
        assertTrue("and not shrunk to nothing", minOf(picture.width, picture.height) >= 32)
    }

    @Test
    fun `the widgets other apps offer are listed by name, with the room they ask for`() {
        system.addInstalledProvidersForProfile(Process.myUserHandle(), fakeWidget(context, "Notes", 250, 110))
        system.addInstalledProvidersForProfile(Process.myUserHandle(), fakeWidget(context, "Agenda", 110, 40))
        val offered = AppWidgets(context).providers()
        assertEquals(listOf("Agenda", "Notes"), offered.map { it.label })
        assertEquals("fake.widgets/fake.widgets.Notes", offered[1].key)
        assertEquals(250, offered[1].minWidthDp)
        assertEquals(110, offered[1].minHeightDp)
    }

    @Test
    fun `a widget is bound at once only when the user has already said yes`() {
        val info = fakeWidget(context, "Notes", 250, 110)
        system.addInstalledProvidersForProfile(Process.myUserHandle(), info)
        system.addInstalledProvider(info)
        val widgets = AppWidgets(context)
        val notes = widgets.providers().single()

        system.setAllowedToBindAppWidgets(false)
        val refused = widgets.allocate()
        assertEquals(BindOutcome.AskUser, widgets.bind(refused, notes))
        val question = widgets.bindIntent(refused, notes)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, question.action)
        assertEquals(refused, question.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        widgets.release(refused)

        system.setAllowedToBindAppWidgets(true)
        val id = widgets.allocate()
        assertEquals(BindOutcome.Bound, widgets.bind(id, notes))
        assertNotNull("a bound widget has a view", widgets.createView(context, id))
        assertNull("an unknown number has none", widgets.createView(context, id + 1000))
    }

    @Test
    fun `only a widget that cannot do without its set-up screen is sent through it`() {
        val widgets = AppWidgets(context)

        fun provider(info: AppWidgetProviderInfo) = WidgetProvider("k", "l", "a", 0, 0, info)
        assertFalse(widgets.needsSetup(provider(fakeWidget(context, "Plain", 110, 40))))
        assertTrue(widgets.needsSetup(provider(fakeWidget(context, "Asking", 110, 40, setup = true))))
        val optional = fakeWidget(context, "Optional", 110, 40, setup = true).apply {
            widgetFeatures = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL
        }
        assertFalse(widgets.needsSetup(provider(optional)))
    }
}
