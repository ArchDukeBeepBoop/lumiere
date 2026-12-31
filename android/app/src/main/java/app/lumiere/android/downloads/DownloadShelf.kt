package app.lumiere.android.downloads

import app.lumiere.android.api.Item
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.minutesInWords
import app.lumiere.android.cache.OfflineShelves
import app.lumiere.android.ui.sizeInWords

/** A saved title as this device last left it. [arrival] is null until it has been looked at. */
internal data class Here(val download: Download, val item: Item, val arrival: Arrival?) {
    val id get() = download.id
    val saved get() = arrival?.saved == true
    val bytes get() = download.size
    val ticksLeft: Long get() = if (item.played) 0 else ((item.runtimeTicks ?: 0) - item.positionTicks).coerceAtLeast(0)
}

/** Added up first: a minute at a time, a shelf of short clips came to nothing at all. */
internal fun minutesOf(ticks: List<Long>): Long = ticks.sum() / TICKS_PER_SECOND / 60

/** A show's episodes that are here, as they follow each other. */
internal class ShowHere(val id: String, val episodes: List<Here>) {
    val name = episodes.first().item.heading
    val bytes = episodes.sumOf { it.bytes }
    val unwatched = episodes.count { !it.item.played }

    /** "4 episodes, 2 unwatched", for its card in place of its facts. */
    val line: String get() {
        val many = if (episodes.size == 1) "1 episode" else "${episodes.size} episodes"
        return when (unwatched) { 0 -> "$many, watched"; episodes.size -> many; else -> "$many, $unwatched unwatched" }
    }

    /** The show itself, from what its episodes tell of it: the Mac may not be there to ask. */
    val show: Item = episodes.first().item.let {
        Item(id = id, name = name, type = "Series", primaryTag = it.seriesPrimaryTag, backdropTag = it.parentBackdropTag.takeIf { _ -> it.parentBackdropId == id },
            genres = it.genres, libraryId = it.libraryId, episodes = episodes.size, episodesWatched = episodes.size - unwatched)
    }
}

/** What is saved on this device, as its page shows it. */
internal class DownloadShelf(val all: List<Here>, lastWatched: (String) -> Long) {
    val saved = all.filter { it.saved }
    val coming = all.filter { it.arrival?.saved == false }
    val shows = saved.filter { it.item.isEpisode }.groupBy { it.item.seriesId ?: it.item.heading }.map { (id, these) -> ShowHere(id, these) }
    val films = saved.filter { !it.item.isEpisode }
    /** What is under way, then what comes next in the shows begun here. */
    val goingOn: List<Item> = saved.map { it.item }.let { items -> OfflineShelves.resume(items, lastWatched) + OfflineShelves.upNext(items, lastWatched) }

    /** "9 hr 20 min to watch · 14.2 GB" */
    val about: String get() {
        val minutes = minutesOf(saved.map { it.ticksLeft })
        val left = when {
            saved.all { it.item.played } -> "All watched"
            minutes > 0 -> "${minutesInWords(minutes)} to watch"
            else -> "Less than a minute to watch"
        }
        return listOf(left, sizeInWords(saved.sumOf { it.bytes })).joinToString(" · ")
    }
}

/** Several titles that go together on a page: a show's episodes, or a film alone. */
internal class Batch(val id: String, val heading: String, val items: List<Item>, val bytes: Long) {
    val minutes = minutesOf(items.map { ((it.runtimeTicks ?: 0) - it.positionTicks).coerceAtLeast(0) })

    /** "Season 2, episodes 3 to 7", "4 episodes", or a film's year. */
    val which: String get() {
        val first = items.first()
        if (!first.isEpisode) return first.year?.toString().orEmpty()
        val numbers = items.mapNotNull { it.indexNumber }
        val season = items.map { it.parentIndexNumber }.distinct().singleOrNull()
        val runs = numbers.size == items.size && numbers.zipWithNext().all { (a, b) -> b == a + 1 }
        return when {
            season == null || !runs -> if (items.size == 1) "1 episode" else "${items.size} episodes"
            items.size == 1 -> "Season $season, episode ${numbers.first()}"
            else -> "Season $season, episodes ${numbers.first()} to ${numbers.last()}"
        }
    }

    companion object {
        /** [titles] put together by show, in the order each first comes. */
        fun of(titles: List<Pair<Item, Long>>): List<Batch> = titles.groupBy { (item, _) -> if (item.isEpisode) item.seriesId ?: item.id else item.id }
            .map { (id, these) -> Batch(id, these.first().first.heading, these.map { it.first }, these.sumOf { it.second }) }
    }
}

/** What could go to make room: [watched] first, then the rest, the largest first. */
internal class Clearing(all: List<Here>) {
    val watched = batches(all.filter { it.saved && it.item.played })
    val unwatched = batches(all.filter { it.saved && !it.item.played })

    private fun batches(these: List<Here>) = Batch.of(these.map { it.item to it.bytes }).sortedByDescending { it.bytes }
}
