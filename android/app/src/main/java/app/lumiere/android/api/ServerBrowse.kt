package app.lumiere.android.api

import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

// What the pages ask the Mac for. Each throws when no answer comes: an empty list means there is nothing.

private const val GRID = "Movie,Series,Video,BoxSet"

/** A page of a library, or of everything, in the grid's order and with its filters. [from] is the A–Z jump. */
suspend fun Server.libraryPage(
    userId: String, parentId: String?, start: Int, limit: Int, sortBy: String, descending: Boolean,
    genre: String? = null, unwatched: Boolean = false, favourites: Boolean = false, from: String? = null,
    types: String = GRID, personId: String? = null, search: String? = null, tag: String? = null,
) = items("Items", mapOf(
    "userId" to userId, "ParentId" to parentId, "Recursive" to "true", "IncludeItemTypes" to types,
    "SortBy" to sortBy, "SortOrder" to if (descending) "Descending" else "Ascending",
    "StartIndex" to "$start", "Limit" to "$limit", "Fields" to Server.FIELDS, "ExcludeExtras" to "true",
    "Genres" to genre, "Tags" to tag, "NameStartsWithOrGreater" to from, "PersonIds" to personId, "SearchTerm" to search,
    "Filters" to listOfNotNull(if (unwatched) "IsUnplayed" else null, if (favourites) "IsFavorite" else null)
        .joinToString(",").ifEmpty { null },
))

/** How many titles are in a [library], as its page lists them. */
suspend fun Server.howMany(userId: String, library: Item): Int = json("Items", mapOf(
    "userId" to userId, "ParentId" to library.id, "Recursive" to "true", "ExcludeExtras" to "true", "Limit" to "1",
    "IncludeItemTypes" to when (library.collectionType) { "movies" -> "Movie"; "tvshows" -> "Series"; "music" -> "MusicAlbum"; else -> "Movie,Video" },
)).getInt("TotalRecordCount")

/** What is starred, of these [types]. */
suspend fun Server.favourites(userId: String, start: Int, count: Int, types: String = "Movie,Series,Episode,Video", by: String = "SortName", descending: Boolean = false) =
    libraryPage(userId, null, start, count, by, descending, favourites = true, types = types)

/** All of them, unless a page is asked for. */
suspend fun Server.collections(userId: String, start: Int = 0, count: Int = 5_000) =
    libraryPage(userId, null, start, count, "SortName", false, types = "BoxSet")

suspend fun Server.newestCollections(userId: String, count: Int) =
    libraryPage(userId, null, 0, count, "DateCreated", true, types = "BoxSet")

/** A library's best rated. */
suspend fun Server.topRated(userId: String, parentId: String, types: String, limit: Int) =
    libraryPage(userId, parentId, 0, limit, "CommunityRating", true, types = types)

/** A title of a library with a backdrop, or of a genre in it, to picture its card. The card does without when none comes. */
suspend fun Server.pictureFor(userId: String, parentId: String, genre: String? = null): Item? = tryTo {
    libraryPage(userId, parentId, 0, 6, "Random", false, genre = genre).firstOrNull { it.backdropTag != null }
}.getOrNull()

/** What was finished most recently, for the Watched Lately row. */
suspend fun Server.watchedLately(userId: String, limit: Int) = items("Items", mapOf(
    "userId" to userId, "Recursive" to "true", "IncludeItemTypes" to "Movie,Episode,Video", "Filters" to "IsPlayed",
    "SortBy" to "DatePlayed", "SortOrder" to "Descending", "Limit" to "$limit", "Fields" to Server.FIELDS,
))

/** Everything ever begun, newest first. What was never played comes last, without a date, and is not history. */
suspend fun Server.history(userId: String, start: Int, count: Int): List<Item> = items("Items", mapOf(
    "userId" to userId, "Recursive" to "true", "IncludeItemTypes" to "Movie,Episode,Video", "SortBy" to "DatePlayed", "SortOrder" to "Descending",
    "StartIndex" to "$start", "Limit" to "$count", "Fields" to Server.FIELDS,
)).filter { it.lastPlayed != null }

suspend fun Server.similar(userId: String, id: String) =
    items("Items/$id/Similar", mapOf("userId" to userId, "Limit" to "16", "Fields" to Server.FIELDS))

suspend fun Server.extras(userId: String, id: String) = items("Users/$userId/Items/$id/SpecialFeatures")

/** A library's genres. They are asked for by library, never of them all: that would name those of the private ones. */
suspend fun Server.genres(userId: String, parentId: String): List<String> =
    items("Genres", mapOf("userId" to userId, "ParentId" to parentId)).map { it.name }

/** People by name: those credited in the libraries [only], or outside the libraries [except]. */
suspend fun Server.people(term: String, only: Set<String> = emptySet(), except: Set<String> = emptySet()) = items("Persons", mapOf(
    "searchTerm" to term, "Limit" to "8", "LibraryIds" to only.joinToString(",").ifEmpty { null },
    "ExcludeLibraryIds" to except.joinToString(",").ifEmpty { null },
))

/** What a person is in, the newest first. */
suspend fun Server.worksOf(userId: String, personId: String, start: Int, count: Int) =
    libraryPage(userId, null, start, count, "PremiereDate,ProductionYear", true, personId = personId, types = "Movie,Series,Video")

fun Server.personImage(id: String, tag: String?) = imageUrl(id, "Primary", tag, 240)

suspend fun Server.playlists(userId: String) =
    items("Items", mapOf("userId" to userId, "Recursive" to "true", "IncludeItemTypes" to "Playlist", "SortBy" to "SortName"))

suspend fun Server.playlistItems(userId: String, id: String) =
    items("Playlists/$id/Items", mapOf("userId" to userId, "Fields" to Server.FIELDS))

/** Titles by id, in the order asked. */
suspend fun Server.byIds(userId: String, ids: List<String>): List<Item> = if (ids.isEmpty()) emptyList() else
    items("Items", mapOf("userId" to userId, "Ids" to ids.joinToString(","), "Fields" to Server.FIELDS)).sortedBy { ids.indexOf(it.id) }

/** Something at random from what is held: an episode of a show, a title of a library, else itself. */
suspend fun Server.shuffleFrom(userId: String, target: Item): Item? = if (target.isPlayable) target else
    items("Items", mapOf("userId" to userId, "parentId" to (target.seriesId ?: target.id), "recursive" to "true",
        "includeItemTypes" to "Movie,Episode", "sortBy" to "Random", "limit" to "1")).firstOrNull()

suspend fun Server.clientSettings(): JSONObject? = tryTo { json("Lumiere/ClientSettings") }.getOrNull()

/** True when the Mac took them. */
suspend fun Server.saveClientSettings(o: JSONObject): Boolean = tryTo { post("Lumiere/ClientSettings", o) }.isSuccess

/** The Mac's private libraries. */
suspend fun Server.privateLibraries(): Set<String> {
    val a = json("Lumiere/Private").optJSONArray("Libraries") ?: return emptySet()
    return List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
}

/** A change the Mac works on for minutes: subtitles found and fitted, a frame taken from a film, a show looked up again. */
internal suspend fun Server.slowPost(path: String, query: Map<String, String?> = emptyMap(), body: JSONObject? = null): String =
    call(Request.Builder().url(url(path, query)).post((body?.toString() ?: "").toRequestBody("application/json".toMediaType())).build(), http.newBuilder().readTimeout(6, TimeUnit.MINUTES).build())

/** Finds the best subtitle in [language] for a title with none, saves it beside the file and fits its timing. */
suspend fun Server.findSubtitle(itemId: String, language: String): String? {
    val found = json("Items/$itemId/RemoteSubtitles", mapOf("language" to language)).optJSONArray("Results") ?: return null
    if (found.length() == 0) return null
    // Trusted, human-made, most downloaded first: the list the server gives is already ranked.
    val pick = (0 until found.length()).map { found.getJSONObject(it) }
        .firstOrNull { !it.optBoolean("MachineTranslated") && !it.optBoolean("AiTranslated") } ?: found.getJSONObject(0)
    slowPost("Items/$itemId/RemoteSubtitles/${pick.getInt("FileId")}", mapOf("sync" to "true"))
    return pick.optString("Release").ifEmpty { "a subtitle" }
}

/** Fits every subtitle file beside a title to its dialogue; how many moved. */
suspend fun Server.syncSubtitles(item: Item): Int = item.sidecars.count { st ->
    tryTo { slowPost("Items/${item.id}/Subtitles/${st.index}/Sync") }.isSuccess
}

/** A collection's order as arranged on the Mac (My Watch Order), which every device follows; null when none was arranged. */
suspend fun Server.watchOrder(collectionId: String): List<String>? = ifThere {
    json("Lumiere/WatchOrder/$collectionId").optJSONArray("Items")?.let { a -> List(a.length()) { a.getString(it) } }?.ifEmpty { null }
}

/** [items] in [order]: those it lists first, as listed; the rest after, oldest first. */
fun inWatchOrder(items: List<Item>, order: List<String>?): List<Item> {
    val rank = order.orEmpty().withIndex().associate { (i, id) -> id to i }
    return items.sortedWith(compareBy<Item> { rank[it.id] ?: Int.MAX_VALUE }.thenBy { it.year ?: 9999 })
}
