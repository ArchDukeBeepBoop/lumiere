package app.lumiere.android.player

import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.cache.WatchLedger
import app.lumiere.android.local.asTitle

/** One of the phone's own videos, as [asked] for: what it is, what follows it in its folder, and where it was left. */
internal class OwnVideo(asked: Screen.Player) {
    private val at = asked.own.indexOfFirst { it.uri == asked.id }.coerceAtLeast(0)
    val title: Item = asked.own[at].asTitle()
    val next: Item? = asked.own.getOrNull(at + 1)?.asTitle()

    /** In seconds. */
    fun place(ledger: WatchLedger): Double = (ledger.get(title.id)?.ticks ?: 0) / TICKS_PER_SECOND.toDouble()

    companion object {
        /** The place is kept on the phone alone, never waiting to be sent. One [finished] or near its end starts again the next time. */
        fun keep(film: Film, finished: Boolean = false) {
            val id = film.item?.takeIf { film.loaded }?.id ?: return
            val ticks = if (finished || film.moment.watched) 0 else (film.clock.now() * TICKS_PER_SECOND).toLong()
            film.state.ledger.position(id, ticks, sent = true)
        }
    }
}

/** Not an episode of a show: a home video, or another loose file. */
internal val Film.isClip: Boolean get() = isOwn || item?.let { it.isEpisode && it.seriesId != null } != true
