package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.local.LocalEntry

/** Where the app is: one screen on top of a stack, Back pops it. */
sealed interface Screen {
    data object Home : Screen
    /** The phone's Library tab: its libraries, Downloads, Favourites, Collections, Playlists. */
    data object PhoneLibrary : Screen
    /** Videos and songs kept on the phone itself, played without the Mac. */
    data object OnThisPhone : Screen
    /** The phone as the TV's remote. */
    data object Remote : Screen
    data class Library(val view: Item) : Screen
    /** [seasonId]: open a show on this season, as an episode card on TV does. */
    data class Detail(val id: String, val seasonId: String? = null) : Screen
    /**
     * [own]: the phone's own videos it is one of, [id] then being its address. The Mac is told nothing of those: it does not have them.
     * [auto] when the next episode started by itself, which counts toward "Still watching?". [burnsIn] false once a file has
     * refused burned-in subtitles. Not a data class: the same title opened again is another showing, with a player of its own.
     */
    class Player(val id: String, val startSeconds: Double?, val auto: Boolean = false, val burnsIn: Boolean = true, val own: List<LocalEntry> = emptyList()) : Screen
    data object Search : Screen
    data object Settings : Screen
    data object Downloads : Screen
    data class Music(val view: Item) : Screen
    data class Album(val id: String) : Screen
    /** [ids]: every artist entry shown as this one (guests folded in); [imageId]/[imageTag]: whose picture. */
    data class Artist(val artist: Item, val libraryId: String, val ids: List<String> = listOf(artist.id),
                      val imageId: String? = artist.id, val imageTag: String? = artist.primaryTag) : Screen
    data object NowPlaying : Screen
    data class Edit(val id: String) : Screen
    data object Favourites : Screen
    data object Collections : Screen
    data object Playlists : Screen
    data class Playlist(val id: String, val name: String) : Screen
    data class Person(val id: String, val name: String) : Screen
    data class Genre(val name: String) : Screen
    /** One music genre's albums, from its card on the Music page. */
    data class MusicGenre(val name: String, val libraryId: String) : Screen
    data object DiagnosticsView : Screen
    data object TvLibrary : Screen
    /** The first-run guide. See `SetupScreen`. */
    data object Setup : Screen
}

/** The players, which have the whole screen to themselves. */
internal val Screen.fillsTheScreen: Boolean get() = this is Screen.Player || this == Screen.NowPlaying
