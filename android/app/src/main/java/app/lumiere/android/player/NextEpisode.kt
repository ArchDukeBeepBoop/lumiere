package app.lumiere.android.player

import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.tryTo
import app.lumiere.android.downloads.KeptShows
import app.lumiere.android.downloads.Saving
import app.lumiere.android.downloads.save
import app.lumiere.android.downloads.saver
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The videos of a folder's Play All, played in turn. */
internal object PlayQueue {
    var items: List<Item> = emptyList()
}

/** The episodes [one] is watched among: a show's own, or its specials. The Mac lists season 0 first, and no special leads to episode 1. */
private fun List<Item>.runOf(one: Item): List<Item> = filter { (it.parentIndexNumber == 0) == (one.parentIndexNumber == 0) }

/** The [count] episodes that follow [one]. */
internal fun List<Item>.following(one: Item, count: Int = 1): List<Item> =
    runOf(one).let { run -> run.indexOfFirst { it.id == one.id }.takeIf { it >= 0 }?.let { run.drop(it + 1).take(count) } }.orEmpty()

/** What follows [item]: the queue's next, or the show's next episode. With no answer from the Mac, the next one saved here. */
internal suspend fun AppState.nextAfter(item: Item): Item? {
    PlayQueue.items.takeIf { queue -> queue.any { it.id == item.id } }?.let { queue -> return queue.getOrNull(queue.indexOfFirst { it.id == item.id } + 1) }
    val series = item.seriesId?.takeIf { item.isEpisode } ?: return null
    val answer = tryTo { server?.episodes(session?.userId.orEmpty(), series, null) }.getOrNull()
    if (answer != null) return ledger.apply(answer).following(item).firstOrNull()
    val known = withContext(Dispatchers.IO) { cache.episodes(series, null) }.ifEmpty { downloads.all.map { it.item }.filter { it.seriesId == series }
        .sortedWith(compareBy({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 })) }
    return known.following(item).firstOrNull { downloads.playable(it.id) != null }
}

/** The episodes up to [last] and it. */
internal fun List<Item>.upTo(last: Item): List<Item> = runOf(last).let { run -> run.take(run.indexOfFirst { it.id == last.id } + 1) }

/** A show's or a season's next episode: where it was left, or where it starts ([startOf]). */
internal suspend fun AppState.nextOf(show: Item): Item? {
    val server = server ?: return null
    val userId = session?.userId ?: return null
    val series = if (show.isSeries) show.id else show.seriesId ?: return null
    if (show.isSeries) server.nextUp(userId, series).firstOrNull { it.seriesId == series }?.let { return it }
    return startOf(server.episodes(userId, series, if (show.isSeries) null else show.id))
}

/** The one of [episodes] left partway through last, or else the first not yet watched, or the first of all. Specials are listed first, but nobody starts a show with one. */
internal fun startOf(episodes: List<Item>): Item? {
    val proper = episodes.filter { it.parentIndexNumber != 0 }.ifEmpty { episodes }
    val left = episodes.filter { it.positionTicks > 0 && !it.played }.maxByOrNull { it.lastPlayed.orEmpty() }
    return left ?: proper.firstOrNull { !it.played } ?: episodes.firstOrNull { !it.played } ?: proper.firstOrNull()
}

/** The title to play for [id]: itself, or the next episode of the show or season it is. */
internal suspend fun AppState.toPlay(id: String): Item {
    val asked = itemToPlay(id)
    if (!asked.isSeries && asked.type != "Season") return asked
    return itemToPlay((nextOf(asked) ?: error("This show has no episodes to play.")).id)
}

/** From the Mac, or as a download carries it. */
private suspend fun AppState.itemToPlay(id: String): Item = try {
    ledger.apply(server?.item(session?.userId.orEmpty(), id) ?: throw ServerError("Signed out."))
} catch (e: IOException) {
    ledger.apply(downloads.find(id)?.item ?: throw e, trustServer = false)
}

/**
 * The two episodes after this one saved to the device while it plays, where Settings asks. Never a private library's. Those
 * saved before go once they have been watched, or a device would fill up with them.
 */
internal suspend fun AppState.keepNextReady(item: Item) {
    val series = item.seriesId ?: return
    val kept = KeptShows.of(app).shows.map { it.id }.toSet()
    if (!settings.keepNextReady || !item.isEpisode || isPrivate(item.libraryId) || series in kept) return
    delay(60_000)
    val mac = server ?: return
    val user = session?.userId ?: return
    val saver = saver ?: return
    val next = (tryTo { mac.episodes(user, series, null) }.getOrNull() ?: return).following(item, count = 2)
    // Those of a kept show are seen to as this one ends.
    for (old in downloads.all.filter { it.kept && it.id != item.id && it.item.seriesId !in kept && next.none { n -> n.id == it.id } })
        if (tryTo { mac.item(user, old.id) }.getOrNull()?.let(old::watchedSince) == true) downloads.remove(old.id)
    for (e in next) {
        // No room, or no answer: the one after it would fare no better.
        if (downloads.find(e.id) == null && tryTo { saver.save(e.id, kept = true) }.getOrNull() !is Saving.Started) return
    }
}
