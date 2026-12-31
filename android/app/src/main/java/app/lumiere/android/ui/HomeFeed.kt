package app.lumiere.android.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.api.CacheOnly
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.byIds
import app.lumiere.android.api.inWords
import app.lumiere.android.api.privateLibraries
import app.lumiere.android.api.tryTo
import app.lumiere.android.api.watchedLately
import app.lumiere.android.enough
import app.lumiere.android.forOutside
import app.lumiere.android.libraries
import app.lumiere.android.tv.Wake
import app.lumiere.android.tv.WatchNext
import app.lumiere.android.videoLibraries
import app.lumiere.android.widget.ResumeWidget
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The titles Home is made of. */
internal data class HomeTitles(
    val libraries: List<Item>,
    val resume: List<Item> = emptyList(),
    /** Added to Up Next by hand. */
    val listed: List<Item> = emptyList(),
    val nextUp: List<Item> = emptyList(),
    /** What is new in each library. */
    val latest: List<Pair<Item, List<Item>>> = emptyList(),
    val watched: List<Item> = emptyList(),
)

/**
 * Home, asked of the Mac: what was saved the last time at once, then what the Mac says now over it. A Mac that is asleep or
 * starting up is asked again until it answers, less often after the first few minutes.
 */
@Stable
internal class HomeFeed(private val state: AppState) {
    var titles by mutableStateOf<HomeTitles?>(null)
        private set
    /** Why [titles] are missing or old, once that is no passing thing. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** How often it has been asked again by hand, and whether that is still being answered. */
    var asks by mutableIntStateOf(0)
        private set
    var asking by mutableStateOf(false)
        private set

    fun again() { asking = true; asks++ }

    suspend fun load() {
        val server = state.server ?: return
        val userId = state.session?.userId ?: return
        if (titles == null) tryTo { withContext(CacheOnly) { read(server, userId, saved = true) } }.onSuccess { titles = it.first }
        sendMarks(server, userId)
        var gaps = 0
        var tries = 0
        while (true) {
            val answer = tryTo { read(server, userId) }
            asking = false
            answer.onSuccess { (now, whole) ->
                titles = now
                problem = null
                tellOthers(server, now)
                if (whole || ++gaps > 2) return
            }.onFailure { if (tries >= 2) problem = it.inWords() }
            delay(if (++tries < 12) 15_000 else 60_000)
        }
    }

    /** The libraries are all it needs. A row that gets no answer stays as it was, and makes the whole of it not [Pair.second] whole. */
    private suspend fun read(server: Server, userId: String, saved: Boolean = false): Pair<HomeTitles, Boolean> = coroutineScope {
        val views = async { server.views(userId) }
        // Before any title: which may be shown here decides how many are asked for.
        // The saved answer is older than what is kept: it would show a library made private since.
        if (!saved || !state.privacyKnown) tryTo { server.privateLibraries() }.onSuccess { state.macPrivate = it }.onFailure { if (!state.privacyKnown) throw it }
        state.views = views.await()
        val old = titles
        var whole = true
        suspend fun row(before: List<Item>?, ask: suspend () -> List<Item>): List<Item> =
            tryTo { ask() }.getOrElse { whole = false; before.orEmpty() }
        val resume = async { row(old?.resume) { state.ledger.apply(state.enough(24) { server.resume(userId, it) }) } }
        val nextUp = async { row(old?.nextUp) { state.enough(24) { server.nextUp(userId, limit = it) } } }
        val watched = async { row(old?.watched) { state.enough(20) { server.watchedLately(userId, it) } } }
        // The list is the ordinary room's: nothing is put on it from the private one.
        val listed = async { row(old?.listed) { if (state.roomOpen) emptyList() else server.byIds(userId, state.settings.watchlist) } }
        val latest = state.videoLibraries.map { library ->
            async { library to row(old?.latest?.firstOrNull { it.first.id == library.id }?.second) { server.latest(userId, library.id) } }
        }
        HomeTitles(state.libraries, resume.await(), listed.await(), nextUp.await(), latest.awaitAll(), watched.await()) to whole
    }

    /** What was watched while the Mac was away goes to it first, or its answer would undo it. */
    private suspend fun sendMarks(server: Server, userId: String) {
        val waiting = state.ledger.waiting
        if (waiting > 0 && state.ledger.flush(server, userId)) Notice.show("Synced", "${counted(waiting, "watched mark")} reached the Mac.", Icons.Default.CloudDone)
    }

    private suspend fun tellOthers(server: Server, now: HomeTitles) {
        state.saverPool = now.latest.flatMap { it.second }
        if (state.isTv) Wake.learn(server)?.let { state.settings.wakeAddress = it }
        // The device's own home screen is seen by anyone.
        if (state.roomOpen) return
        ResumeWidget.update(state.app)
        if (state.isTv) WatchNext.publish(state.app, now.resume.forOutside(state.privateLibraries))
    }
}
