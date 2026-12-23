package app.lumiere.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue

/**
 * What the headset's theater goes by, as the lobby and Settings offer it: the place round you, the screen in it and how you
 * sit. [store] is where the theater reads it. A test holds the two lists of places the same.
 */
class QuestPlaces(store: SharedPreferences) {
    /** Handed out anew at each change, whoever makes it, so that a page showing one of these is drawn again. */
    private var kept by mutableStateOf(store, neverEqualPolicy())

    /** Held here: Android keeps a listener only for as long as something else does. */
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { now, _ -> kept = now }

    init { store.registerOnSharedPreferenceChangeListener(changed) }

    /** Which of [all] a film plays in. */
    var chosen: Int
        get() = all.indexOfFirst { it.first == kept.getString("place", null) }.coerceAtLeast(0)
        set(i) = kept.edit().putString("place", all[i].first).apply()

    private val place: String get() = all[chosen].first

    /** The chosen place's own, or the last chosen anywhere, or Medium. */
    var size: Int
        get() = kept.getInt(key("size", place), kept.getInt("size", 1))
        set(v) = keep(v, key("size", place), "size")

    var seat: Int
        get() = seatOf(place) { key, otherwise -> kept.getInt(key, otherwise) }
        set(v) = keep(v, *seatKeys(place).toTypedArray())

    /** The chosen place's seats, where they are rows; null where they are Near, Middle and Far. */
    val seatNames: List<String>? get() = ROWS[place]

    var recline: Int
        get() = kept.getInt("recline", 0)
        set(v) = keep(v, "recline")

    var tvSize: Int
        get() = kept.getInt("tvSize", 4)
        set(v) = keep(v, "tvSize")

    private fun keep(v: Int, vararg keys: String) = kept.edit().apply { keys.forEach { putInt(it, v) } }.apply()

    /** The screen off the wall it hangs on. */
    fun leaveWall() = kept.edit().remove("mounted").apply()

    /** The film's controls back where they start, in every theater after. */
    fun forgetMoved() = kept.edit().apply { MOVED_KEYS.forEach { remove(it) } }.apply()

    companion object : OnePerApp<QuestPlaces>({ QuestPlaces(it.getSharedPreferences("quest.screen", Context.MODE_PRIVATE)) }) {
        /** Each place's saved name and its label, in the theater's order. */
        val all = listOf(
            "ROOM" to "Your Room", "CINEMA" to "Cinema", "CABIN" to "Cabin", "STATION" to "Space Station",
            "LAKE" to "Lakeside", "CLOUDS" to "Above the Clouds", "MOON" to "The Moon", "SPACE" to "Space", "DARK" to "The Dark",
        )

        /** Where the theater keeps how far the controls were carried, by hand and by controller (ScreenPlace.movedKey). */
        val MOVED_KEYS = listOf("moved.RAY", "moved.TOUCH")

        /** Where a place keeps its own "size" or "seat" (the theater's ScreenPlace reads the same). */
        fun key(what: String, place: String): String = "$what.$place"

        /** The places whose seats are rows, front to back. Each row has its own picture (the theater's Place.rows). */
        val ROWS = mapOf("CINEMA" to listOf("Front", "Middle", "Back"))

        /**
         * [place]'s seat, asked of [read] by name and with what to say when it isn't kept. A place of rows starts you in the
         * back one and keeps its row to itself. Any other has its own, else the last chosen anywhere, else Middle.
         */
        fun seatOf(place: String, read: (String, Int) -> Int): Int =
            ROWS[place]?.let { read(key("seat", place), it.lastIndex) } ?: read(key("seat", place), read("seat", 1))

        /** Where a choice of [place]'s seat is kept: a row only as that place's own; any other also as the start for places not yet set. */
        fun seatKeys(place: String): List<String> = if (place in ROWS) listOf(key("seat", place)) else listOf(key("seat", place), "seat")
    }
}
