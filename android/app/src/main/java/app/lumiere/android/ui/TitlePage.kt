package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.NextIn
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.extras
import app.lumiere.android.api.inWatchOrder
import app.lumiere.android.api.inWords
import app.lumiere.android.api.nextInCollection
import app.lumiere.android.api.similar
import app.lumiere.android.api.tryTo
import app.lumiere.android.api.watchOrder
import app.lumiere.android.cache.childrenOrSaved
import app.lumiere.android.cache.episodesOrSaved
import app.lumiere.android.cache.itemOrSaved
import app.lumiere.android.cache.seasonsOrSaved
import app.lumiere.android.downloads.download
import app.lumiere.android.mark
import app.lumiere.android.player.nextOf
import app.lumiere.android.star
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * What a title's page is made of, on the phone and the TV alike. A part the Mac doesn't answer for keeps what it last had.
 * [opensOn]: the season to open on, where the way here named one.
 */
@Stable
internal class TitlePage(private val state: AppState, val id: String, private val opensOn: String?) {
    var item by mutableStateOf<Item?>(null)
        private set
    /** Why the title isn't here. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** The Mac answered, and has no such title. */
    var gone by mutableStateOf(false)
        private set
    /** How often it has been asked again by hand. */
    var asks by mutableIntStateOf(0)
        private set

    private var found by mutableStateOf<List<Item>>(emptyList())
    var newestFirst by mutableStateOf(state.settings.seasonsNewestFirst(id))
        private set
    val seasons: List<Item> get() = inSeasonOrder(found, newestFirst)
    var season by mutableStateOf<Item?>(null)

    /** The chosen season's, once they have come. Until then the last one's stay, so that the remote does. */
    var episodes by mutableStateOf<List<Item>>(emptyList())
        private set
    /** The season [episodes] are of. */
    var episodesOf by mutableStateOf<String?>(null)
        private set
    var noEpisodes by mutableStateOf<String?>(null)
        private set
    var onlyUnwatched by mutableStateOf(false)
    /** Those the page shows. */
    val listed: List<Item> get() = if (onlyUnwatched) episodes.filter { !it.played } else episodes
    private val read = HashMap<String, List<Item>>()

    /** What a collection or a folder holds. */
    var contents by mutableStateOf<List<Item>>(emptyList())
        private set
    var similar by mutableStateOf<List<Item>>(emptyList())
        private set
    var extras by mutableStateOf<List<Item>>(emptyList())
        private set
    /** A show's next episode. */
    var next by mutableStateOf<Item?>(null)
        private set
    /** What comes after it in its franchise. */
    var follows by mutableStateOf<NextIn?>(null)
        private set

    /** What Play plays: the title, a show's next episode, or the first of a collection not yet watched. */
    val plays: Item? get() = item?.let { title ->
        if (title.isSeries) next else if (title.isPlayable) title else contents.filter { it.isPlayable || it.isSeries }.let { all -> all.firstOrNull { !it.played } ?: all.firstOrNull() }
    }

    /** What the button that plays it says. */
    val playWords: String get() {
        val title = item
        val next = plays
        return when {
            title == null || next == null -> "Play"
            title.isPlayable -> if (title.positionTicks > 0) "Resume" else "Play"
            title.isSeries -> if (title.played) "Watch Again" else playWords(next)
            else -> "Play ${next.name}"
        }
    }

    /** Whose languages it plays in: its own file's, or for a show an episode's. */
    val streams: List<MediaStream> get() = item?.streams.orEmpty().ifEmpty { (next ?: episodes.firstOrNull())?.streams.orEmpty() }

    suspend fun load(): Unit = coroutineScope {
        val server = state.server ?: return@coroutineScope
        val userId = state.session?.userId ?: return@coroutineScope
        val title = tryTo { state.itemOrSaved(id) }.getOrElse {
            if (item == null) { gone = (it as? ServerError)?.code == 404; problem = it.inWords() }
            return@coroutineScope
        }
        item = title
        problem = null
        launch { tryTo { server.similar(userId, id) }.onSuccess { similar = state.wanted(it) } }
        launch { tryTo { server.extras(userId, id) }.onSuccess { extras = it } }
        when {
            title.isSeries -> {
                launch { tryTo { state.seasonsOrSaved(id) }.onSuccess(::take) }
                launch { tryTo { state.nextOf(title) }.onSuccess { next = it?.let(state.ledger::apply) } }
            }
            title.isFolder -> launch {
                tryTo { state.childrenOrSaved(id).let { if (title.type == "BoxSet") inWatchOrder(it, server.watchOrder(id)) else it } }.onSuccess { contents = state.visible(it) }
            }
        }
        if (state.isTv) launch { tryTo { server.nextInCollection(userId, title) }.onSuccess { after -> follows = after?.takeIf { !state.hides(it.item.libraryId) } } }
    }

    private fun take(all: List<Item>) {
        found = all
        val open = season?.id ?: opensOn
        season = seasons.firstOrNull { it.id == open } ?: seasons.firstOrNull { (it.unplayedCount ?: 0) > 0 } ?: seasons.firstOrNull()
    }

    suspend fun loadEpisodes() {
        val of = season?.id ?: return
        read[of]?.let { show(of, it) }
        tryTo { state.episodesOrSaved(id, of) }.onSuccess { show(of, it) }.onFailure { if (of !in read) { show(of, emptyList()); noEpisodes = it.inWords() } }
    }

    private fun show(of: String, these: List<Item>) {
        if (these.isNotEmpty()) read[of] = these
        episodes = these
        episodesOf = of
        noEpisodes = null
    }

    /** The season [by] places on from the chosen one. False when there is none. */
    fun turn(by: Int): Boolean {
        val to = seasons.getOrNull(seasons.indexOfFirst { it.id == season?.id } + by) ?: return false
        season = to
        return true
    }

    fun again() { problem = null; noEpisodes = null; asks++ }

    fun turnOrder() {
        newestFirst = !newestFirst
        state.settings.setSeasonsNewestFirst(id, newestFirst)
    }

    /** Watched or not: here at once, and on the Mac when it can be reached. */
    fun mark(watched: Boolean) {
        val title = item ?: return
        item = title.copy(played = watched, positionTicks = 0)
        state.act { state.mark(listOf(title), watched) }
    }

    fun star() {
        val title = item ?: return
        state.act { state.star(title, !title.favorite); item = item?.copy(favorite = !title.favorite) }
    }

    fun markSeason(watched: Boolean) {
        // Not while the last season's are still shown.
        val of = season?.takeIf { it.id == episodesOf } ?: return
        val these = episodes.filter { it.played != watched }
        show(of.id, episodes.map { it.copy(played = watched, positionTicks = 0) })
        state.act { state.mark(these, watched, "${of.name} marked as ${if (watched) "watched" else "unwatched"}") }
    }

    /** The chosen season's episodes not yet on this device, as far as there is room for them. */
    fun saveSeason() = state.act {
        val wanted = if (season?.id == episodesOf) episodes.filter { state.downloads.find(it.id) == null } else return@act
        val started = wanted.takeWhile { state.download(it.id) }.size
        when {
            started == wanted.size -> Notice.show("Downloading ${counted(started, "episode")}")
            started > 0 -> Notice.failed("Downloading ${counted(started, "episode")}. There's no room for the rest.")
            else -> Notice.failed("There's no room for them.")
        }
    }
}

/** The page of [id], asked for as it opens and whenever something is marked. */
@Composable
internal fun titlePage(state: AppState, id: String, opensOn: String? = null): TitlePage {
    val page = kept("title") { TitlePage(state, id, opensOn) }
    WhileSeen(page, page.asks, state.changes) { page.load() }
    WhileSeen(page, page.asks, state.changes, page.season?.id) { page.loadEpisodes() }
    return page
}

/** A show's seasons in their order, or the newest first. Its specials are last either way. */
internal fun inSeasonOrder(seasons: List<Item>, newestFirst: Boolean): List<Item> {
    val (specials, rest) = seasons.partition { (it.indexNumber ?: 0) == 0 || it.name.contains("Special", ignoreCase = true) }
    return (if (newestFirst) rest.asReversed() else rest) + specials
}

/** Where a season's row opens: on the [next] to watch, or the first not watched. */
internal fun opensAt(episodes: List<Item>, next: String?): Int =
    (episodes.indexOfFirst { it.id == next }.takeIf { it >= 0 } ?: episodes.indexOfFirst { !it.played }).coerceAtLeast(0)
