package app.lumiere.android.music

import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.artists
import app.lumiere.android.api.firstFrom
import app.lumiere.android.api.musicGenres
import app.lumiere.android.api.playlists
import app.lumiere.android.api.tracks
import app.lumiere.android.ui.Pages
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

enum class MusicTab { Listen, Albums, Artists, Genres, Songs, Playlists }

/** Plays [songs], from [start]. Played in the private room, they stay unnamed outside the window. */
fun AppState.listen(songs: List<Item>, start: Int = 0) = Music.play(app, server, songs, start, roomOpen)

/** The orders songs can be listed in, as the Mac has them. */
enum class TrackOrder(val label: String, val sortBy: List<String>, val descending: Boolean) {
    Title("Title", listOf("SortName"), false),
    Artist("Artist", listOf("AlbumArtist", "Album", "ParentIndexNumber", "IndexNumber"), false),
    Album("Album", listOf("Album", "ParentIndexNumber", "IndexNumber"), false),
    Time("Time", listOf("Runtime"), true),
    Added("Date Added", listOf("DateCreated"), true),
    Plays("Plays", listOf("PlayCount"), true),
}

/** The orders albums can be listed in. */
enum class AlbumOrder(val label: String, val sortBy: String, val descending: Boolean) {
    Title("Title", "SortName", false),
    Artist("Artist", "AlbumArtist,ProductionYear", false),
    Newest("Newest", "ProductionYear", true),
    Added("Date Added", "DateCreated", true),
}

/** What albums or songs are narrowed to. [decade]: its first year. */
data class MusicChoice(val starred: Boolean = false, val unheard: Boolean = false, val genre: String? = null, val decade: Int? = null) {
    val plain: Boolean get() = this == MusicChoice()

    /** As the server is asked for it. */
    val asked: Map<String, String?> get() = mapOf(
        "Filters" to listOfNotNull("IsFavorite".takeIf { starred }, "IsUnplayed".takeIf { unheard }).joinToString(",").ifEmpty { null },
        "Genres" to genre, "Years" to decade?.let { (it..it + 9).joinToString(",") },
    )
}

/** What a long list can be jumped along by. The first stands for whatever comes before A. */
val LETTERS: List<String> = listOf("#") + ('A'..'Z').map { it.toString() }

/** Of [names], in order: the first at [letter] or after it, or null where they have all gone by. */
fun fromLetter(names: List<String>, letter: String): Int? =
    if (letter == LETTERS.first()) 0 else names.indexOfFirst { filed(it) >= letter.lowercase() }.takeIf { it >= 0 }

/** An artist as their list has them in order. */
private fun filed(name: String): String = name.lowercase().removePrefix("the ")

/** The letter [name] is under. [artist]: listed without its "The", as titles are not. */
fun letterOf(name: String, artist: Boolean = false): String = (if (artist) filed(name) else name).take(1).uppercase().takeIf { it in LETTERS } ?: LETTERS.first()

/** What a music library's page has read of each of its tabs. */
class MusicShelves(private val server: Server, private val userId: String, private val library: String) {
    private val albums = mutableMapOf<Pair<AlbumOrder, MusicChoice>, Pages<Item>>()
    fun albums(order: AlbumOrder = AlbumOrder.Title, choice: MusicChoice = MusicChoice()): Pages<Item> = albums.getOrPut(order to choice) {
        Pages(100, Item::id) { at, count -> server.albums(userId, library, at, count, order.sortBy, order.descending, narrowed = choice.asked) }
    }

    /** Every artist at once, so that a guest can be folded under the artist they joined. */
    val artists = Pages(5000, { g: ArtistGroup -> g.item.id }) { at, count -> if (at == 0) ArtistGroups.group(server.artists(userId, library, 0, count)) else emptyList() }
    val genres = Pages(500, Item::id) { at, _ -> if (at == 0) server.musicGenres(userId, library) else emptyList() }
    val playlists = Pages(500, Item::id) { at, _ -> if (at == 0) server.playlists(userId) else emptyList() }

    private val songs = mutableMapOf<Pair<TrackOrder, MusicChoice>, Pages<Item>>()
    fun songs(order: TrackOrder, choice: MusicChoice = MusicChoice()): Pages<Item> = songs.getOrPut(order to choice) {
        Pages(100, Item::id) { at, count -> server.tracks(userId, library, at, count, order.sortBy, order.descending, narrowed = choice.asked) }
    }

    /** Where the albums from [letter] on begin, by title, read that far. */
    suspend fun albumsFrom(letter: String, choice: MusicChoice): Int? = from(letter, "MusicAlbum", choice, albums(AlbumOrder.Title, choice))
    suspend fun songsFrom(letter: String, choice: MusicChoice): Int? = from(letter, "Audio", choice, songs(TrackOrder.Title, choice))

    private suspend fun from(letter: String, type: String, choice: MusicChoice, pages: Pages<Item>): Int? =
        if (letter == LETTERS.first()) 0 else server.firstFrom(userId, library, type, letter, choice.asked)?.let { pages.upTo(it.id) }

    /** As many of the songs as a queue takes, not only those read so far: in [order], or any for a shuffle. */
    suspend fun toPlay(order: TrackOrder?, choice: MusicChoice = MusicChoice()): List<Item> =
        server.tracks(userId, library, 0, 500, order?.sortBy ?: listOf("Random"), order?.descending ?: false, narrowed = choice.asked)
}

/** An album's own order. */
internal val BY_DISC = listOf("ParentIndexNumber", "IndexNumber", "SortName")

/** An album, and its songs by disc and number. */
class AlbumPage(val album: Item, val songs: List<Item>)

suspend fun Server.albumPage(userId: String, id: String): AlbumPage = coroutineScope {
    val songs = async { tracks(userId, id, 0, 500, BY_DISC) }
    AlbumPage(item(userId, id), songs.await())
}

/** An artist's most played songs, their albums, newest first, and every song they are on. */
class ArtistPage(val top: List<Item>, val albums: List<Item>, val songs: List<Item>)

/** [ids]: every credit folded under the artist, so that songs where they are a guest are here too. */
suspend fun Server.artistPage(userId: String, library: String, ids: List<String>): ArtistPage = coroutineScope {
    val who = ids.joinToString(",")
    val top = async { tracks(userId, null, 0, 10, listOf("PlayCount", "SortName"), true, who) }
    val albums = async { albums(userId, library, 0, 200, "ProductionYear", true, who) }
    ArtistPage(top.await(), albums.await(), tracks(userId, null, 0, 500, TrackOrder.Album.sortBy, artistId = who))
}
