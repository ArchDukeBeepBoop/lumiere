package app.lumiere.android.ui.cards

import app.lumiere.android.api.Item
import app.lumiere.android.api.ShowCounts
import app.lumiere.android.isAnime
import app.lumiere.android.ui.counted

/** How a library's titles are drawn on their side, as on the Mac: each as the thing they would have come in. */
enum class CardStyle(val title: String) {
    Ticket("Cinema ticket"), Volume("Manga volume"), Cel("Animation cel"), Tape("Video tape"), Unit("Unit card"), Box("Box set"),
    /** Upright, as everywhere else. */
    Poster("Posters");

    companion object {
        /** What a library may be given. A box set is a collection's alone. */
        val choices = entries - Box

        fun usual(shows: Boolean, anime: Boolean) = if (shows) (if (anime) Volume else Tape) else (if (anime) Cel else Ticket)

        /** [stored]: what was chosen for each library, "id=Tape,id=Poster". */
        fun of(library: Item, stored: String): CardStyle =
            chosen(stored)[library.id] ?: usual(library.collectionType == "tvshows", library.isAnime)

        /** The card of [item], which is in [library]. */
        fun of(item: Item, library: Item?, stored: String): CardStyle = when {
            item.type == "BoxSet" -> Box
            library != null && library.id in chosen(stored) -> chosen(stored).getValue(library.id)
            else -> usual(item.isSeries || item.isEpisode || item.type == "Season", library?.isAnime == true)
        }

        private fun chosen(stored: String): Map<String, CardStyle> = stored.split(',').mapNotNull { pair ->
            val (id, name) = pair.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            entries.firstOrNull { it.name == name }?.let { id to it }
        }.toMap()

        /** [stored] with [library] given [style], or its usual one for none. */
        fun storing(style: CardStyle?, library: String, stored: String): String =
            (chosen(stored) - library + listOfNotNull(style?.let { library to it })).toSortedMap().map { "${it.key}=${it.value.name}" }.joinToString(",")
    }
}

/** How Home tells what you stopped in the middle of from what you have not opened yet. */
enum class ProgressLook(val title: String) {
    Film("Film frame and poster"), Ticket("Torn and whole tickets"), Slate("Still and clapperboard"), Plain("Same stills in both");

    companion object {
        /** The private room's are always plain. */
        fun inUse(chosen: Int, inRoom: Boolean): ProgressLook = if (inRoom) Plain else entries.getOrElse(chosen) { Film }

        /** Where a ticket is torn: how far in you are, held where both halves still read. */
        fun tear(progress: Float?): Float = (progress ?: 0.4f).coerceIn(0.4f, 0.72f)
    }
}

/** "2 seasons · 24 episodes" */
internal val ShowCounts.line: String get() = listOfNotNull(seasons.takeIf { it > 0 }?.let { counted(it, "season") }, counted(episodes, "episode")).joinToString(" · ")

/** A Japanese title down a volume's spine, a character to a line. */
object SpineTitle {
    const val MOST = 9
    private fun japanese(c: Char) = c in '\u3040'..'\u30FF' || c in '\u4E00'..'\u9FFF'

    /** Null for a title that isn't Japanese: that one is written sideways. */
    fun characters(title: String?): List<String>? {
        if (title == null || title.none(::japanese)) return null
        val all = title.split(Regex("\\s+")).dropLastWhile { it.none(::japanese) }.joinToString("").map(::upright)
        return if (all.size > MOST) all.take(MOST - 1) + "︙" else all
    }

    private fun upright(c: Char): String = when (c) { 'ー', '-', '\u2013', '\u2014' -> "｜"; '…' -> "︙"; '〜', '～', '~' -> "≀"; else -> "$c" }
}
