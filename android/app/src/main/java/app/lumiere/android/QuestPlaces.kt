package app.lumiere.android

import android.content.Context

/**
 * Where to Watch, chosen from the Quest's window before a film: the places
 * its theater offers (the quest flavor's Places, kept the same by its test),
 * saved where the theater reads them as it opens.
 */
object QuestPlaces {
    /** Each place's saved name and its label, in the theater's order. */
    val all = listOf(
        "ROOM" to "Your Room", "CINEMA" to "Cinema", "CABIN" to "Cabin", "STATION" to "Space Station",
        "LAKE" to "Lakeside", "CLOUDS" to "Above the Clouds", "MOON" to "The Moon", "SPACE" to "Space", "DARK" to "The Dark",
    )

    private fun prefs(c: Context) = c.getSharedPreferences("quest.screen", Context.MODE_PRIVATE)

    fun chosen(c: Context): Int = all.indexOfFirst { it.first == prefs(c).getString("place", null) }.coerceAtLeast(0)

    fun choose(c: Context, i: Int) { prefs(c).edit().putString("place", all[i].first).apply() }

    /** Where a place keeps its own "size" or "seat" (the theater's ScreenPlace reads the same). */
    fun key(what: String, place: String): String = "$what.$place"

    /** The chosen place's own [what], or the last chosen anywhere, or [otherwise]. */
    fun remembered(c: Context, what: String, otherwise: Int): Int {
        val place = all[chosen(c)].first
        return prefs(c).let { p -> if (what == "seat") seatOf(place) { k, d -> p.getInt(k, d) } else p.getInt(key(what, place), p.getInt(what, otherwise)) }
    }

    fun remember(c: Context, what: String, v: Int) {
        val place = all[chosen(c)].first
        prefs(c).edit().apply { (if (what == "seat") seatKeys(place) else listOf(key(what, place), what)).forEach { putInt(it, v) } }.apply()
    }

    /**
     * The places whose seats are rows, each drawn from its own: the cinema's front, middle and
     * back (the theater's Place.rows, kept the same by its test). Seat's Near, Middle and Far
     * are those rows there, front to back.
     */
    val ROWS = mapOf("CINEMA" to listOf("Front", "Middle", "Back"))

    /** The chosen place's seats, where they are rows; null where they are Near, Middle and Far. */
    fun seatNames(c: Context): List<String>? = ROWS[all[chosen(c)].first]

    /**
     * [place]'s seat, read through [read] (a store's getInt with its default). A place of rows starts
     * you in its back row, the user's (2026-10-27), and keeps its row to itself: Near at the lake is no
     * reason to move up in the cinema. Any other place's, its own or the last chosen anywhere, else Middle.
     */
    fun seatOf(place: String, read: (String, Int) -> Int): Int =
        ROWS[place]?.let { read(key("seat", place), it.lastIndex) } ?: read(key("seat", place), read("seat", 1))

    /** Where a choice of [place]'s seat is kept: a row only as that place's own; any other also as the start for places not yet set. */
    fun seatKeys(place: String): List<String> = if (place in ROWS) listOf(key("seat", place)) else listOf(key("seat", place), "seat")
}
