package app.lumiere.android.cache

import app.lumiere.android.api.Item

/** Continue Watching and Up Next made from the downloads and the [WatchLedger], for when the Mac doesn't answer. */
object OfflineShelves {

    /** Started and unfinished, most recently watched first. */
    fun resume(items: List<Item>, lastWatched: (String) -> Long): List<Item> =
        items.filter { it.positionTicks > 0 && !it.played }.sortedByDescending { lastWatched(it.id) }

    /** For each show with a watched episode here, the next one here after the last watched, the show watched last first. Not one that is part-way: [resume] has it. */
    fun upNext(items: List<Item>, lastWatched: (String) -> Long): List<Item> =
        items.filter { it.isEpisode && it.seriesId != null }
            .groupBy { it.seriesId!! }
            .mapNotNull { (_, episodes) ->
                if (episodes.any { it.positionTicks > 0 && !it.played }) return@mapNotNull null
                val ordered = episodes.sortedWith(compareBy({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }))
                val furthest = ordered.indexOfLast { it.played }
                if (furthest < 0) return@mapNotNull null
                ordered.drop(furthest + 1).firstOrNull { !it.played }
                    ?.let { next -> next to (episodes.maxOfOrNull { lastWatched(it.id) } ?: 0L) }
            }
            .sortedByDescending { it.second }
            .map { it.first }
}
