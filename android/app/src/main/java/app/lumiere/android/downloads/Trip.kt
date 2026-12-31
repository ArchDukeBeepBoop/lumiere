package app.lumiere.android.downloads

import app.lumiere.android.api.Packed
import app.lumiere.android.api.minutesInWords
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.sizeInWords

/** What a trip may be filled from. [key]: what the Mac knows it by. */
internal enum class TripFrom(val key: String, val title: String) {
    Watching("watching", "What You're Watching"), Starred("starred", "Favourites"), New("new", "New Films")
}

/**
 * What the Mac chose for a trip of so many [minutes], of which [here] are on this device already. [left]: the shows and films
 * taken out again.
 */
internal data class Trip(val minutes: Long, val here: Long, val titles: List<Packed>, val left: Set<String> = emptySet()) {
    val batches = Batch.of(titles.map { it.item to it.bytes })
    val going = batches.filter { it.id !in left }
    val packed = going.sumOf { it.minutes }
    val bytes = going.sumOf { it.bytes }

    /** The minutes still empty, or 0 when only a few are. */
    val short: Long = (minutes - here - packed).takeIf { it >= 20 } ?: 0

    fun taking(id: String, on: Boolean) = copy(left = if (on) left - id else left + id)
    fun with(more: List<Packed>) = copy(titles = titles + more.filter { one -> titles.none { it.item.id == one.item.id } })

    /** "11 titles, 7 hr 50 min, 4.2 GB" */
    val about: String get() = listOf(counted(going.sumOf { it.items.size }, "title"), minutesInWords(packed), sizeInWords(bytes)).joinToString(", ")

    companion object {
        val HOURS = listOf(2, 4, 8, 12, 20)
    }
}
