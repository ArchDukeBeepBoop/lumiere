package app.lumiere.android.music

import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.artists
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

/** What a music library's page has read of each of its tabs. */
class MusicShelves(private val server: Server, private val userId: String, private val library: String) {
    val albums = Pages(100, Item::id) { at, count -> server.albums(userId, library, at, count) }

    /** Every artist at once, so that a guest can be folded under the artist they joined. */
    val artists = Pages(5000, { g: ArtistGroup -> g.item.id }) { at, count -> if (at == 0) ArtistGroups.group(server.artists(userId, library, 0, count)) else emptyList() }
    val genres = Pages(500, Item::id) { at, _ -> if (at == 0) server.musicGenres(userId, library) else emptyList() }
    val playlists = Pages(500, Item::id) { at, _ -> if (at == 0) server.playlists(userId) else emptyList() }

    private val songs = mutableMapOf<TrackOrder, Pages<Item>>()
    fun songs(order: TrackOrder): Pages<Item> = songs.getOrPut(order) {
        Pages(100, Item::id) { at, count -> server.tracks(userId, library, at, count, order.sortBy, order.descending) }
    }

    /** As many of the songs as a queue takes, not only those read so far: in [order], or any for a shuffle. */
    suspend fun toPlay(order: TrackOrder?): List<Item> =
        server.tracks(userId, library, 0, 500, order?.sortBy ?: listOf("Random"), order?.descending ?: false)
}

/** An album, and its songs by disc and number. */
class AlbumPage(val album: Item, val songs: List<Item>)

suspend fun Server.albumPage(userId: String, id: String): AlbumPage = coroutineScope {
    val songs = async { tracks(userId, id, 0, 500, listOf("ParentIndexNumber", "IndexNumber", "SortName")) }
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
