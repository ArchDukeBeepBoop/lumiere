package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.inWords
import app.lumiere.android.api.setFavorite
import app.lumiere.android.api.tryTo
import app.lumiere.android.cache.childrenOrSaved
import app.lumiere.android.cache.episodesOrSaved
import app.lumiere.android.music.listen
import app.lumiere.android.player.nextOf
import app.lumiere.android.ui.Notice
import kotlinx.coroutines.launch

// What the buttons and menus of a title do, wherever they are. Each says that it is done, and offers it back where it can.

/** [work] in the window's own scope, so that it goes on once a menu has closed. What went wrong is said on the screen. */
fun AppState.act(work: suspend () -> Unit) {
    scope.launch { tryTo { work() }.onFailure { Notice.failed(it.inWords()) } }
}

/** To its page. A song has none: it plays. */
fun AppState.open(item: Item) = when {
    item.isAlbum -> push(Screen.Album(item.id))
    item.isAudio -> listen(listOf(item))
    item.type == "Playlist" -> push(Screen.Playlist(item.id, item.name))
    item.type == "Person" -> push(Screen.Person(item.id, item.name))
    else -> push(Screen.Detail(item.id))
}

/** Playing it from where it was left, if it was. */
fun playing(item: Item) = Screen.Player(item.id, item.positionTicks.takeIf { it > 0 }?.let { it.toDouble() / TICKS_PER_SECOND })

fun AppState.resume(item: Item) = push(playing(item))

/** The page that tells of it: its own, or for an episode its show's, on its season. */
fun detailOf(item: Item): Screen = if (item.isEpisode && item.seriesId != null) Screen.Detail(item.seriesId, item.seasonId) else Screen.Detail(item.id)

/** Into Up Next, or out of it. */
fun AppState.list(item: Item, listed: Boolean) {
    settings.setQueued(item.id, listed)
    changes++
    Notice.show(if (listed) "Added to Up Next" else "Removed from Up Next") { settings.setQueued(item.id, !listed); changes++ }
}

/** Everything put into Up Next by hand comes out of it. */
fun AppState.clearUpNext() {
    val before = settings.watchlist
    settings.watchlist = emptyList()
    changes++
    Notice.show("Up Next cleared", "What you are partway through stays.") { settings.watchlist = before; changes++ }
}

/**
 * Marks [items] watched or not, here at once and on the Mac when it can be reached, and says so in [words]. Taking it back
 * touches only what this changed: unmarking a whole show would forget the episodes seen long before.
 */
suspend fun AppState.mark(items: List<Item>, watched: Boolean, words: String = if (watched) "Marked as Watched" else "Marked as Unwatched") {
    // Where that can't be known, there is no taking it back.
    val changed = tryTo { items.flatMap { partsOf(it) }.filter { it.played != watched } }.getOrNull()
    items.forEach { ledger.setPlayed(server, it.id, watched) }
    marked(items, watched)
    Notice.show(words, undo = changed?.let { were -> { act { were.forEach { ledger.putBack(server, it) }; marked(items, !watched) } } })
}

private fun AppState.marked(items: List<Item>, watched: Boolean) {
    val ids = items.map { it.id }.toSet()
    justWatched = if (watched) justWatched + ids else justWatched - ids
    changes++
}

/** What a mark on [item] reaches: itself, or everything that can be watched in it. */
private suspend fun AppState.partsOf(item: Item): List<Item> = when {
    item.isSeries -> episodesOrSaved(item.id, null)
    item.type == "Season" && item.seriesId != null -> episodesOrSaved(item.seriesId, item.id)
    item.isFolder -> childrenOrSaved(item.id).flatMap { partsOf(it) }
    else -> listOf(item)
}

/** Takes [items] off the history: that they were watched and where they were left. Nothing brings the dates back, so it is asked about first. */
suspend fun AppState.forgetWatching(items: List<Item>) {
    items.forEach { ledger.setPlayed(server, it.id, false) }
    marked(items, false)
    Notice.show("Removed from your history")
}

fun AppState.notInterested(item: Item) {
    fun hide(on: Boolean) {
        settings.notInterested = settings.notInterested - item.id + (if (on) listOf(item.id) else emptyList())
        changes++
    }
    hide(true)
    Notice.show("You won't see it on Home") { hide(false) }
}

suspend fun AppState.star(item: Item, starred: Boolean) {
    server?.setFavorite(item.id, starred) ?: return
    changes++
    Notice.show(if (starred) "Added to Favourites" else "Removed from Favourites")
}

/** Play on a show: its next episode. */
fun AppState.playSeries(series: Item) = act {
    nextOf(series)?.let { push(Screen.Player(it.id, null)) } ?: Notice.failed("Nothing to play yet.")
}
