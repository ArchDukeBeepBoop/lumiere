package app.lumiere.android

/** The TV Home's rows: the keys they are kept by, in the app's own order, and their names. */
object TvRows {
    private val named = linkedMapOf(
        "continue" to "Continue Watching", "nextup" to "Next Up", "finish" to "Finish the Season",
        "series" to "Continue the Series", "franchise" to "Continue the Franchise", "pinned" to "Your Collections",
        "libraries" to "Libraries", "recent" to "Recently Added", "because" to "Because You Watched",
        "topfilms" to "Top 10 Films", "topseries" to "Top 10 Series", "topanime" to "Top 10 Anime",
        "genres" to "Genres", "collections" to "Collections", "watched" to "Watched Lately",
    )
    val all: List<String> = named.keys.toList()
    fun name(key: String): String = named[key] ?: key
}

/** A saved order of Home's rows, with each row added since put after the one it follows in the app's own order. */
object RowOrder {
    fun merged(saved: List<String>, all: List<String>): List<String> {
        val out = saved.filter { it in all }.toMutableList()
        all.forEachIndexed { i, key ->
            if (key in out) return@forEachIndexed
            val before = all.take(i).lastOrNull { it in out }
            out.add(if (before == null) 0 else out.indexOf(before) + 1, key)
        }
        return out
    }
}
