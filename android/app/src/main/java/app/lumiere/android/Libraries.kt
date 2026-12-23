package app.lumiere.android

import app.lumiere.android.api.CacheOnly
import app.lumiere.android.api.Item
import app.lumiere.android.api.genres
import app.lumiere.android.api.is3D
import app.lumiere.android.api.people
import app.lumiere.android.api.pictureFor
import app.lumiere.android.api.setPrivate
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** What the Mac calls libraries, and hold only titles of the others. */
private val LISTS = setOf("boxsets", "playlists")

/** A library of anime, told by its name: the Mac has no kind for them. */
val Item.isAnime: Boolean get() = name.contains("anime", ignoreCase = true)

/** This room's libraries, in the Mac's order. */
val AppState.libraries: List<Item> get() = visibleViews(views).filter { it.collectionType !in LISTS }
val AppState.videoLibraries: List<Item> get() = libraries.filter { it.collectionType != "music" }
val AppState.musicLibrary: Item? get() = libraries.firstOrNull { it.collectionType == "music" }

/** A library's own page: music has one of its own kind. */
fun pageOf(library: Item): Screen = if (library.collectionType == "music") Screen.Music(library) else Screen.Library(library)

/**
 * The library [item] is in. Home lists the libraries, but a film can open before it has, and the window of the Quest's
 * theater never draws Home: they are read from the saved copy then, or asked for.
 */
suspend fun AppState.libraryOf(item: Item): Item? {
    val server = server
    val userId = session?.userId
    if (views.isEmpty() && server != null && userId != null) {
        val saved = tryTo { withContext(CacheOnly) { server.views(userId) } }.getOrNull()
        (saved ?: tryTo { server.views(userId) }.getOrNull())?.let { views = it }
    }
    return views.firstOrNull { it.id == item.libraryId }
}

/** A 3D title: marked so in its name, or kept in a library called 3D. */
fun AppState.is3D(item: Item): Boolean = item.is3D || views.any { it.id == item.libraryId && it.name.contains("3D", ignoreCase = true) }

/**
 * [count] titles for this room out of a list of both rooms'. The Mac knows nothing of rooms, and most of the titles last
 * watched may be private ones: more are asked for until enough are left.
 */
suspend fun AppState.enough(count: Int, ask: suspend (limit: Int) -> List<Item>): List<Item> = enoughOf(count, ::wanted, ask)

internal suspend fun enoughOf(count: Int, keep: (List<Item>) -> List<Item>, ask: suspend (limit: Int) -> List<Item>): List<Item> {
    var limit = count
    var all = ask(limit)
    while (keep(all).size < count && all.size >= limit && limit < 600) {
        limit = minOf(limit * 5, 600)
        // Some are better than none, when the rest don't come.
        all = tryTo { ask(limit) }.getOrElse { break }
    }
    return keep(all).take(count)
}

/** Those that may be named outside the app's own window. One whose library is not known is left out with the [private] ones. */
fun List<Item>.forOutside(private: Set<String>): List<Item> = filter { it.libraryId != null && it.libraryId !in private }

/** A genre, and a title to picture it. */
data class GenreCard(val name: String, val picture: Item?)

/**
 * The first of the genres of this room's libraries, each pictured by a title of one of them. Asked for once for each set of
 * libraries: genres hardly ever change, and each picture is a question of its own.
 */
suspend fun AppState.genreCards(): List<GenreCard> {
    val server = server ?: return emptyList()
    val userId = session?.userId ?: return emptyList()
    val libraries = videoLibraries.map { it.id }.toSet()
    knownGenres[libraries]?.let { return it }
    return coroutineScope {
        val held = libraries.map { id -> async { server.genres(userId, id).map { it to id } } }.awaitAll().flatten()
        genresOf(held).map { (name, ids) -> async { GenreCard(name, server.pictureFor(userId, ids.random(), name)) } }.awaitAll()
    }.also { if (it.isNotEmpty()) knownGenres[libraries] = it }
}

/** Genre and library pairs as each genre once, in order, with every library that has it. */
internal fun genresOf(held: List<Pair<String, String>>): List<Pair<String, List<String>>> =
    held.groupBy({ it.first.lowercase() }, { it }).toSortedMap().values.take(GENRES).map { same -> same.first().first to same.map { it.second } }

/** How many genres are offered. */
private const val GENRES = 16

/** People by name, credited in this room's libraries. */
suspend fun AppState.peopleNamed(term: String): List<Item> {
    val server = server ?: return emptyList()
    return when {
        !roomOpen -> if (privacyKnown) server.people(term, except = privateLibraries) else emptyList()
        privateLibraries.isEmpty() -> emptyList()
        else -> server.people(term, only = privateLibraries)
    }
}

/** Puts a library in the Private Room or takes it out: on the Mac for every device, or here alone where this device keeps its own list. */
suspend fun AppState.setPrivate(library: String, on: Boolean) {
    val mac = server
    if (settings.privateFollowsMac && mac != null) macPrivate = mac.setPrivate(library, on)
    else settings.privateLibraries = settings.privateLibraries.let { if (on) it + library else it - library }
    changes++
}
