package app.lucent.launcher.apps

/** The shelves of the app library, in the order they are shown. */
enum class AppCategory {
    Social,
    Productivity,
    Entertainment,
    Creativity,
    Games,
    Travel,
    News,
    Shopping,
    Tools,
    Other,
}

/**
 * Sorts apps onto shelves with nothing but what the phone already knows: the category an app
 * declares for itself (or its store declared for it), and failing that, the words in its
 * name. Nothing is looked up anywhere; an app nobody can place goes to [AppCategory.Other].
 */
object AppCategories {
    // The values of android.content.pm.ApplicationInfo.category, restated so that the sorting
    // can run, and be tested, without a phone.
    private const val SYSTEM_GAME = 0
    private const val SYSTEM_AUDIO = 1
    private const val SYSTEM_VIDEO = 2
    private const val SYSTEM_IMAGE = 3
    private const val SYSTEM_SOCIAL = 4
    private const val SYSTEM_NEWS = 5
    private const val SYSTEM_MAPS = 6
    private const val SYSTEM_PRODUCTIVITY = 7
    private const val SYSTEM_ACCESSIBILITY = 8

    /** The shelf for what the system calls [systemCategory]; null when it says nothing. */
    fun fromSystem(systemCategory: Int): AppCategory? = when (systemCategory) {
        SYSTEM_GAME -> AppCategory.Games
        SYSTEM_AUDIO, SYSTEM_VIDEO -> AppCategory.Entertainment
        SYSTEM_IMAGE -> AppCategory.Creativity
        SYSTEM_SOCIAL -> AppCategory.Social
        SYSTEM_NEWS -> AppCategory.News
        SYSTEM_MAPS -> AppCategory.Travel
        SYSTEM_PRODUCTIVITY -> AppCategory.Productivity
        SYSTEM_ACCESSIBILITY -> AppCategory.Tools
        else -> null
    }

    fun of(app: AppEntry): AppCategory = app.category ?: guess(app.packageName, app.label)

    /** A shelf from the words of a package name and a label, in French or English. */
    fun guess(packageName: String, label: String): AppCategory {
        val words = (packageName.split('.') + AppSearch.normalize(label).split(' ')).filter { it.length > 1 }
        for ((category, keywords) in Keywords) {
            if (words.any { word -> keywords.any { matches(word, it) } }) return category
        }
        return AppCategory.Other
    }

    /** A word names a keyword when it starts with it; long keywords may also sit inside it. */
    private fun matches(word: String, keyword: String) =
        word.startsWith(keyword) || (keyword.length >= LONG_KEYWORD && keyword in word)

    private const val LONG_KEYWORD = 6

    // Ordered: the first shelf with a matching word wins, so the more telling words come first.
    private val Keywords: List<Pair<AppCategory, List<String>>> = listOf(
        AppCategory.Games to listOf("game", "jeu", "puzzle", "arcade", "chess", "echecs", "solitaire", "sudoku"),
        AppCategory.Travel to listOf(
            "maps", "carte", "cartes", "plans", "navigation", "gps", "waze", "uber", "bolt", "taxi", "sncf", "transit",
            "transport", "travel", "voyage", "booking", "airbnb", "hotel", "flight", "blablacar",
        ),
        AppCategory.Shopping to listOf(
            "shop", "boutique", "achat", "amazon", "ebay", "vinted", "leboncoin", "aliexpress", "bank", "banque",
            "pay", "wallet", "portefeuille", "finance", "bourse", "crypto", "revolut", "lydia", "budget",
        ),
        AppCategory.Social to listOf(
            "whatsapp", "telegram", "signal", "messenger", "messag", "sms", "mms", "chat", "instagram", "facebook",
            "snapchat", "tiktok", "twitter", "discord", "reddit", "mastodon", "linkedin", "contacts", "dialer",
            "phone", "telephone", "mail", "courriel", "gmail", "outlook",
        ),
        AppCategory.Creativity to listOf(
            "camera", "photo", "gallery", "galerie", "editor", "retouche", "draw", "dessin", "paint", "sketch", "canva",
        ),
        AppCategory.Entertainment to listOf(
            "youtube", "netflix", "spotify", "deezer", "music", "musique", "video", "player", "lecteur", "podcast",
            "radio", "twitch", "disney", "primevideo", "molotov", "tv",
        ),
        AppCategory.News to listOf(
            "news", "actu", "info", "journal", "presse", "magazine", "lemonde", "reader", "books", "livre", "kindle",
            "kiosk", "kiosque", "feed", "rss",
        ),
        AppCategory.Productivity to listOf(
            "calendar", "calendrier", "agenda", "notes", "notepad", "docs", "sheets", "slides", "drive", "office",
            "word", "excel", "keep", "tasks", "todo", "reminder", "rappel", "pdf", "translat", "traduction", "scanner",
            "dropbox", "notion",
        ),
        AppCategory.Tools to listOf(
            "settings", "reglages", "parametres", "calculator", "calculatrice", "clock", "deskclock", "horloge",
            "files", "fichiers", "filemanager", "documentsui", "weather", "meteo", "browser", "navigateur", "chrome",
            "firefox", "recorder", "dictaphone", "compass", "boussole", "flashlight", "torche", "security",
            "systemmanager", "update", "backup", "vending", "appgallery", "market", "store", "download", "tools",
            "outils", "assistant",
        ),
    )
}
