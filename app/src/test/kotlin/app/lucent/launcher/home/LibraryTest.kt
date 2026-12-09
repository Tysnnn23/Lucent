package app.lucent.launcher.home

import android.content.ComponentName
import android.os.Process
import app.lucent.launcher.apps.AppCategories
import app.lucent.launcher.apps.AppCategory
import app.lucent.launcher.apps.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryTest {
    private fun app(packageName: String, label: String, installedAt: Long = 0L, category: AppCategory? = null) =
        AppEntry(ComponentName(packageName, "$packageName.Main"), Process.myUserHandle(), label, installedAt, category)

    @Test
    fun `apps are shelved by what they say they are, then by the words in their name`() {
        // What the app (or its store) declares wins over any word in its name.
        assertEquals(
            AppCategory.Games,
            AppCategories.of(app("com.studio.maps", "Cartes au trésor", category = AppCategory.Games)),
        )
        assertEquals(AppCategory.Travel, AppCategories.of(app("com.google.android.apps.maps", "Maps")))
        assertEquals(AppCategory.Social, AppCategories.of(app("com.whatsapp", "WhatsApp")))
        assertEquals(AppCategory.Social, AppCategories.of(app("com.google.android.apps.messaging", "Messages")))
        assertEquals(AppCategory.Creativity, AppCategories.of(app("com.hihonor.camera", "Appareil photo")))
        assertEquals(AppCategory.Entertainment, AppCategories.of(app("com.google.android.youtube", "YouTube")))
        assertEquals(AppCategory.Productivity, AppCategories.of(app("com.vendor.x", "Agenda")))
        assertEquals(AppCategory.Tools, AppCategories.of(app("com.android.settings", "Paramètres")))
        assertEquals(AppCategory.Tools, AppCategories.of(app("com.vendor.calc", "Calculatrice")))
        assertEquals(AppCategory.Shopping, AppCategories.of(app("fr.mabanque.app", "Ma Banque")))
        assertEquals(AppCategory.News, AppCategories.of(app("fr.quotidien", "Le Journal")))
        assertEquals(AppCategory.Other, AppCategories.of(app("org.example.zzz", "Zzz")))
        // A short keyword must start a word: a "player" is not a way to "pay".
        assertEquals(AppCategory.Entertainment, AppCategories.of(app("org.example.player", "Player")))
    }

    @Test
    fun `the system's own categories are understood, and its silence too`() {
        assertEquals(AppCategory.Games, AppCategories.fromSystem(0))
        assertEquals(AppCategory.Entertainment, AppCategories.fromSystem(1))
        assertEquals(AppCategory.Entertainment, AppCategories.fromSystem(2))
        assertEquals(AppCategory.Travel, AppCategories.fromSystem(6))
        assertNull(AppCategories.fromSystem(-1))
        assertNull(AppCategories.fromSystem(99))
    }

    @Test
    fun `every app is on exactly one category shelf, and empty shelves are left out`() {
        val apps = listOf(
            app("com.whatsapp", "WhatsApp"),
            app("org.example.notes", "Notes"),
            app("org.example.todo", "Tâches", category = AppCategory.Productivity),
            app("org.example.zzz", "Zzz"),
        )
        val shelves = buildLibrary(apps, emptyMap())
        // Nothing was opened yet and nothing says when it was installed: categories only.
        assertEquals(
            listOf(AppCategory.Social, AppCategory.Productivity, AppCategory.Other),
            shelves.map { (it.title as LibraryTitle.Category).category },
        )
        assertEquals(apps.map { it.key }.sorted(), shelves.flatMap { it.apps }.map { it.key }.sorted())
        assertEquals(shelves.size, shelves.map { it.id }.toSet().size)
    }

    @Test
    fun `what is used most leads its shelf and the suggestions, what came last leads the recent ones`() {
        val apps = (1..7).map { app("org.example.notes$it", "Notes $it", installedAt = it * 1000L) }
        val counts = mapOf(apps[4].key to 9, apps[1].key to 3)
        val shelves = buildLibrary(apps, counts)

        val suggestions = shelves.first { it.title == LibraryTitle.Suggestions }
        assertEquals(listOf(apps[4], apps[1]), suggestions.apps)

        val recent = shelves.first { it.title == LibraryTitle.Recent }
        assertEquals(listOf(apps[6], apps[5], apps[4], apps[3]), recent.apps)

        val shelf = shelves.first { it.title == LibraryTitle.Category(AppCategory.Productivity) }
        assertEquals(listOf(apps[4], apps[1], apps[0], apps[2]), shelf.apps.take(4))
        assertEquals(7, shelf.apps.size)
        assertTrue(buildLibrary(emptyList(), counts).isEmpty())
    }
}
