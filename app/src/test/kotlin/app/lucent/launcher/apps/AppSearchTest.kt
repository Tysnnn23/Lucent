package app.lucent.launcher.apps

import android.content.ComponentName
import android.os.Process
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSearchTest {
    private fun app(label: String) =
        AppEntry(ComponentName("pkg.${label.hashCode()}", "Main"), Process.myUserHandle(), label)

    private val apps = listOf(
        "Appareil photo", "Agenda", "Calculatrice", "Météo", "Messages", "Réglages", "Téléphone",
        "Play Store", "YouTube Music", "Google Maps", "Maps.me", "WhatsApp",
    ).map(::app)
    private val search = AppSearch(apps)

    private fun find(query: String) = search.search(query).map { it.label }

    @Test
    fun `nothing typed finds nothing`() {
        assertTrue(find("").isEmpty())
        assertTrue(find("   ").isEmpty())
    }

    @Test
    fun `accents and capitals do not matter`() {
        assertEquals("Météo", find("meteo").first())
        assertEquals("Réglages", find("REG").first())
        assertEquals("Téléphone", find("télé").first())
    }

    @Test
    fun `the start of the name beats the start of a later word, which beats the middle`() {
        assertEquals(listOf("Maps.me", "Google Maps"), find("maps"))
        // Within a rank, the shorter name is the closer match.
        assertEquals(listOf("Météo", "Maps.me", "Messages", "Google Maps", "YouTube Music"), find("m").take(5))
        assertEquals("WhatsApp", find("sapp").single())
    }

    @Test
    fun `an exact name comes first`() {
        assertEquals("Agenda", find("agenda").first())
    }

    @Test
    fun `initials find multi-word names`() {
        assertEquals("Appareil photo", find("ap").first { it == "Appareil photo" })
        assertTrue("ps should find Play Store", "Play Store" in find("ps"))
        assertTrue("ym should find YouTube Music", "YouTube Music" in find("ym"))
    }

    @Test
    fun `letters in order find a name despite a missing one`() {
        assertTrue("wtsap should find WhatsApp", "WhatsApp" in find("wtsap"))
        assertTrue("clcl should find Calculatrice", "Calculatrice" in find("clcl"))
    }

    @Test
    fun `unrelated text finds nothing`() {
        assertTrue(find("zzzz").isEmpty())
    }

    @Test
    fun `results are capped`() {
        val many = AppSearch((1..40).map { app("App $it") })
        assertEquals(8, many.search("app").size)
    }

    @Test
    fun `suggestions put the most opened apps first and are never empty`() {
        val counts = mapOf(apps[6].key to 9, apps[3].key to 4)
        val suggested = suggestedApps(apps, counts, limit = 4).map { it.label }
        assertEquals(listOf("Téléphone", "Météo", "Appareil photo", "Agenda"), suggested)
        assertEquals(apps.take(3), suggestedApps(apps, emptyMap(), limit = 3))
    }
}
