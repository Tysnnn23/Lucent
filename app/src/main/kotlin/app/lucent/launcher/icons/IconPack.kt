package app.lucent.launcher.icons

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/** An icon pack installed on the phone. */
data class IconPackInfo(val packageName: String, val label: String)

/**
 * Icon packs are ordinary apps that announce themselves with a well-known intent and carry a
 * list, `appfilter.xml`, saying which of their pictures stands for which app. This is the
 * format nearly every pack on Android is published in. Lucent only reads those pictures:
 * nothing is ever run from a pack.
 */
class IconPacks(private val context: Context) {
    fun installed(): List<IconPackInfo> {
        val manager = context.packageManager
        return PACK_ACTIONS
            .flatMap { action ->
                runCatching { manager.queryIntentActivities(Intent(action), 0) }.getOrDefault(emptyList())
            }
            .map { IconPackInfo(it.activityInfo.packageName, it.loadLabel(manager).toString()) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Reads the pack's list; null when the pack is gone or has none. */
    fun load(packageName: String): IconPack? = runCatching {
        val resources = context.packageManager.getResourcesForApplication(packageName)
        val entries = openAppFilter(resources, packageName)?.let(AppFilter::parse) ?: return null
        IconPack(packageName, resources, entries)
    }.getOrNull()

    @Suppress("DiscouragedApi") // The list is found by name: that is the format.
    private fun openAppFilter(resources: Resources, packageName: String): XmlPullParser? {
        val id = resources.getIdentifier("appfilter", "xml", packageName)
        if (id != 0) return resources.getXml(id)
        // Some packs ship the list as a plain file instead.
        return runCatching {
            Xml.newPullParser().apply { setInput(resources.assets.open("appfilter.xml"), null) }
        }.getOrNull()
    }

    private companion object {
        val PACK_ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME")
    }
}

/** A pack's pictures, by the app they stand for. */
class IconPack(val packageName: String, private val resources: Resources, private val entries: Map<String, String>) {
    val size: Int get() = entries.size

    /** The pack's picture for [component], or null when the pack has none for it. */
    @Suppress("DiscouragedApi")
    fun drawable(component: ComponentName, densityDpi: Int): Drawable? {
        val name = entries[component.flattenToString()] ?: return null
        val id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) return null
        return runCatching { resources.getDrawableForDensity(id, densityDpi, null) }.getOrNull()
    }
}

/** Reads `appfilter.xml`: `<item component="ComponentInfo{package/activity}" drawable="name"/>`. */
object AppFilter {
    private const val PREFIX = "ComponentInfo{"

    /** @return drawable names by flattened component ("package/activity"). */
    fun parse(parser: XmlPullParser): Map<String, String> {
        val entries = HashMap<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                val key = component?.let(::componentKey)
                // The first entry for an app wins, as in the launchers the format comes from.
                if (key != null && !drawable.isNullOrBlank()) entries.putIfAbsent(key, drawable)
            }
            event = parser.next()
        }
        return entries
    }

    /** "ComponentInfo{a.b/a.b.Main}" to "a.b/a.b.Main"; null for anything else (packs also list calendars, masks…). */
    fun componentKey(component: String): String? {
        if (!component.startsWith(PREFIX) || !component.endsWith("}")) return null
        val flat = component.substring(PREFIX.length, component.length - 1)
        return ComponentName.unflattenFromString(flat)?.flattenToString()
    }
}
