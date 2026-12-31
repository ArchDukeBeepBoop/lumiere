package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.Device
import app.lumiere.android.Diagnostics
import app.lumiere.android.GenreCard
import app.lumiere.android.api.Franchise
import app.lumiere.android.api.Item
import app.lumiere.android.api.NextIn
import app.lumiere.android.api.albums
import app.lumiere.android.api.collections
import app.lumiere.android.api.ifThere
import app.lumiere.android.api.inWatchOrder
import app.lumiere.android.api.newestCollections
import app.lumiere.android.api.nextInCollection
import app.lumiere.android.api.pictureFor
import app.lumiere.android.api.similar
import app.lumiere.android.api.topRated
import app.lumiere.android.api.tryTo
import app.lumiere.android.api.watchOrder
import app.lumiere.android.enough
import app.lumiere.android.genreCards
import app.lumiere.android.isAnime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** The rows of Home that take many questions, asked once the first rows are up. */
internal data class HomeExtras(
    val topFilms: List<Item> = emptyList(),
    val topSeries: List<Item> = emptyList(),
    val topAnime: List<Item> = emptyList(),
    val genres: List<GenreCard> = emptyList(),
    /** A title of each library to picture it, by the library's id. */
    val pictures: Map<String, Item> = emptyMap(),
    // The rest are the TV's.
    /** The next episode of each season with three or fewer left. */
    val finish: List<Item> = emptyList(),
    /** A title watched lately, with others like it. */
    val because: List<Pair<Item, List<Item>>> = emptyList(),
    /** The newest collections, each with its titles. */
    val collections: List<Pair<Item, List<Item>>> = emptyList(),
    /** The collections given a row of their own, each with its titles. */
    val pinned: List<Pair<Item, List<Item>>> = emptyList(),
    val franchise: NextIn? = null,
)

/** What the extras follow from: they are asked for again when it changes, and not on every return to Home. */
private data class Source(val libraries: List<String>, val next: List<String>, val watched: List<String>, val pinned: List<String>)

private class Extras {
    var value by mutableStateOf(HomeExtras())
    /** What [value] was wholly answered for. */
    var of: Source? = null
}

@Composable
internal fun homeExtras(state: AppState, titles: HomeTitles): HomeExtras {
    val held = kept("extras") { Extras() }
    val source = Source(titles.libraries.map { it.id }, titles.nextUp.map { it.id }, titles.watched.map { it.id }, state.settings.pinnedCollections)
    LaunchedEffect(source) {
        if (held.of == source) return@LaunchedEffect
        delay(if (Device.lowMemory) 1_500 else 600)
        val (now, whole) = state.readExtras(titles, held.value)
        held.value = now
        if (whole) held.of = source
    }
    return held.value
}

/** The extras, and whether every part of them was answered. One that was not stays as it is in [old]. */
private suspend fun AppState.readExtras(titles: HomeTitles, old: HomeExtras): Pair<HomeExtras, Boolean> = coroutineScope {
    val server = server ?: return@coroutineScope old to false
    val userId = session?.userId ?: return@coroutineScope old to false
    var whole = true
    fun <T> part(before: T, ask: suspend CoroutineScope.() -> T) = async {
        tryTo { coroutineScope(ask) }.getOrElse { Diagnostics.note("home: ${it.message}"); whole = false; before }
    }
    fun top(before: List<Item>, libraries: List<Item>, types: String) = part(before) {
        enough(10) { limit -> libraries.map { async { server.topRated(userId, it.id, types, limit) } }.awaitAll().flatten().sortedByDescending { it.communityRating ?: 0.0 } }
    }
    val (anime, others) = titles.libraries.partition { it.isAnime }
    val films = top(old.topFilms, others.filter { it.collectionType == "movies" }, "Movie")
    val series = top(old.topSeries, others.filter { it.collectionType == "tvshows" }, "Series")
    val cartoons = top(old.topAnime, anime, "Movie,Series")
    val genres = part(old.genres) { genreCards().take(12) }
    val pictures = part(old.pictures) {
        titles.libraries.map { async { it.id to (old.pictures[it.id] ?: picture(userId, it)) } }.awaitAll()
            .mapNotNull { (id, picture) -> picture?.let { id to it } }.toMap()
    }
    val finish = part(old.finish) {
        titles.nextUp.filter { it.seriesId != null && !it.startsSeason }.map { next ->
            async { next.takeIf { server.episodes(userId, next.seriesId!!, next.seasonId).count { !it.played } in 1..3 } }
        }.awaitAll().filterNotNull()
    }.takeIf { isTv }
    val because = part(old.because) {
        titles.watched.distinctBy { it.seriesId ?: it.id }.take(2).map { seen ->
            async { seen to wanted(server.similar(userId, seen.seriesId ?: seen.id)) }
        }.awaitAll()
    }.takeIf { isTv }
    val collections = part(old.collections) {
        enough(12) { server.newestCollections(userId, it) }.map { async { it to server.children(userId, it.id) } }.awaitAll()
            .filter { (_, held) -> held.size > 1 && allShown(held) }
    }
    val pinned = part(old.pinned) {
        settings.pinnedCollections.map { id ->
            async { ifThere { server.item(userId, id) }?.let { it to inWatchOrder(server.children(userId, id), server.watchOrder(id)) } }
        }.awaitAll().filterNotNull().filter { allShown(it.second) }
    }.takeIf { isTv }
    val franchise = part(old.franchise) {
        Franchise.candidates(titles.watched).firstNotNullOfOrNull { id ->
            // A show part way through is Up Next's.
            ifThere { server.item(userId, id) }?.takeIf { it.type == "Movie" || it.played }
                ?.let { server.nextInCollection(userId, it, unwatched = true) }?.takeIf { wanted(listOf(it.item)).isNotEmpty() }
        }
    }.takeIf { isTv }
    HomeExtras(films.await(), series.await(), cartoons.await(), genres.await(), pictures.await(), finish?.await().orEmpty(),
        because?.await().orEmpty(), collections.await(), pinned?.await().orEmpty(), franchise?.await()) to whole
}

/** Of a collection's titles: whether none is the other room's. One that is keeps the whole collection off Home. */
private fun AppState.allShown(held: List<Item>): Boolean = held.none { hides(it.libraryId) }

/** Music has no backdrops: the album played most. */
private suspend fun AppState.picture(userId: String, library: Item): Item? = server?.run {
    if (library.collectionType == "music") tryTo { albums(userId, library.id, 0, 1, "PlayCount", true).firstOrNull() }.getOrNull()
    else pictureFor(userId, library.id)
}

/** The first episode of a season after the first: the one before it is finished. */
internal val Item.startsSeason: Boolean get() = indexNumber == 1 && (parentIndexNumber ?: 1) > 1
