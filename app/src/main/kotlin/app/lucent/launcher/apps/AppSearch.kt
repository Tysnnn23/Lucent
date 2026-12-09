package app.lucent.launcher.apps

import java.text.Normalizer

/**
 * Finds apps by name the way people type: without accents or capitals, by the start of any
 * word, by initials, or loosely by letters in order.
 */
class AppSearch(apps: List<AppEntry>) {
    private class Indexed(val app: AppEntry, val name: String, val words: List<String>, val order: Int)

    private val index = apps.mapIndexed { order, app ->
        val name = normalize(app.label)
        Indexed(app, name, name.split(' ').filter { it.isNotEmpty() }, order)
    }

    /** Best matches first; an empty or blank [query] matches nothing. */
    fun search(query: String, limit: Int = DEFAULT_LIMIT): List<AppEntry> {
        val needle = normalize(query)
        if (needle.isEmpty()) return emptyList()
        return index
            .mapNotNull { entry -> rank(entry, needle)?.let { it to entry } }
            .sortedWith(compareBy({ it.first }, { it.second.name.length }, { it.second.order }))
            .take(limit)
            .map { it.second.app }
    }

    /** Lower is better; null means no match. */
    private fun rank(entry: Indexed, needle: String): Int? = when {
        entry.name == needle -> EXACT
        entry.name.startsWith(needle) -> PREFIX
        entry.words.any { it.startsWith(needle) } -> WORD_PREFIX
        needle.length >= 2 && initials(entry).startsWith(needle) -> INITIALS
        entry.name.contains(needle) -> CONTAINS
        needle.length >= 3 && isSubsequence(needle, entry.name) -> LOOSE
        else -> null
    }

    private fun initials(entry: Indexed) = buildString { entry.words.forEach { append(it[0]) } }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var matched = 0
        for (char in haystack) {
            if (char == needle[matched]) {
                matched++
                if (matched == needle.length) return true
            }
        }
        return false
    }

    companion object {
        const val DEFAULT_LIMIT = 8
        private const val EXACT = 0
        private const val PREFIX = 1
        private const val WORD_PREFIX = 2
        private const val INITIALS = 3
        private const val CONTAINS = 4
        private const val LOOSE = 5

        private val Marks = Regex("\\p{Mn}+")
        private val Separators = Regex("[^\\p{L}\\p{N}]+")

        /** Lower case, accents removed, punctuation collapsed to single spaces. */
        fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Marks, "")
            .lowercase()
            .replace(Separators, " ")
            .trim()
    }
}

/**
 * Apps to offer before anything is typed: the ones opened most often from Lucent, then the
 * rest in home-screen order so the row is never empty.
 */
fun suggestedApps(apps: List<AppEntry>, launchCounts: Map<String, Int>, limit: Int = AppSearch.DEFAULT_LIMIT) =
    apps.withIndex()
        .sortedWith(compareBy({ -(launchCounts[it.value.key] ?: 0) }, { it.index }))
        .take(limit)
        .map { it.value }
