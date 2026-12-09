package app.lucent.launcher.home

import app.lucent.launcher.apps.AppCategories
import app.lucent.launcher.apps.AppCategory
import app.lucent.launcher.apps.AppEntry

/** What a shelf of the app library is called. */
sealed interface LibraryTitle {
    /** The apps opened most often from Lucent. */
    data object Suggestions : LibraryTitle

    /** The apps installed last. */
    data object Recent : LibraryTitle

    data class Category(val category: AppCategory) : LibraryTitle
}

/** One shelf: a title and its apps, the ones to show first coming first. */
data class LibrarySection(val title: LibraryTitle, val apps: List<AppEntry>) {
    val id: String
        get() = when (title) {
            LibraryTitle.Suggestions -> "suggestions"
            LibraryTitle.Recent -> "recent"
            is LibraryTitle.Category -> "category:${title.category.name}"
        }
}

/** How many apps the two shelves that are not categories hold: a card shows that many whole. */
const val LIBRARY_HIGHLIGHTS = 4

/** A card shows this many apps large when it has more than fit; the rest gather in its last cell. */
const val LIBRARY_LARGE_ICONS = 3
const val LIBRARY_SMALL_ICONS = 4

/**
 * Every installed app, sorted onto shelves: what is used most, what arrived last, then one
 * shelf per category that has apps. Unlike the pages, the library is never arranged by hand,
 * and an app taken off the pages is still found here.
 *
 * @param apps every installed app, in alphabetical order.
 * @param launchCounts how often each app (by key) was opened from Lucent.
 */
fun buildLibrary(apps: List<AppEntry>, launchCounts: Map<String, Int>): List<LibrarySection> {
    if (apps.isEmpty()) return emptyList()
    val sections = ArrayList<LibrarySection>()

    fun used(app: AppEntry) = launchCounts[app.key] ?: 0

    // Only what was really opened is "suggested": with no history yet the shelf is left out
    // rather than filled with arbitrary apps.
    val suggested = apps.filter { used(it) > 0 }.sortedByDescending(::used).take(LIBRARY_HIGHLIGHTS)
    if (suggested.isNotEmpty()) sections += LibrarySection(LibraryTitle.Suggestions, suggested)

    val recent = apps.filter { it.installedAt > 0 }.sortedByDescending { it.installedAt }.take(LIBRARY_HIGHLIGHTS)
    if (recent.isNotEmpty()) sections += LibrarySection(LibraryTitle.Recent, recent)

    val shelves = apps.groupBy(AppCategories::of)
    for (category in AppCategory.entries) {
        val shelf = shelves[category] ?: continue
        // The most used come first and so are the ones shown large; ties keep alphabetical order.
        sections += LibrarySection(LibraryTitle.Category(category), shelf.sortedByDescending(::used))
    }
    return sections
}
