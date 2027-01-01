package app.lumiere.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicStation
import app.lumiere.android.api.addToPlaylist
import app.lumiere.android.api.inWords
import app.lumiere.android.api.newPlaylist
import app.lumiere.android.api.playlistItems
import app.lumiere.android.api.playlists
import app.lumiere.android.api.radio
import app.lumiere.android.api.removeFromLibrary
import app.lumiere.android.api.removeFromPlaylist
import app.lumiere.android.api.tracks
import app.lumiere.android.api.tryTo
import app.lumiere.android.musicLibrary
import app.lumiere.android.star
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LField
import app.lumiere.android.ui.MenuEntry
import app.lumiere.android.ui.MenuList
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.Question
import app.lumiere.android.ui.counted

/**
 * What the page something was held on knows of it. [ids]: every entry of an artist's. [queueAt]: its place in the queue.
 * [songs]: those of an album or an artist on this phone, which the Mac knows nothing of.
 */
class HeldFrom(val library: String? = null, val ids: List<String>? = null, val queueAt: Int? = null, val songs: List<Item>? = null, val picture: Any? = null)

/** What is held now came from here. */
private var heldFrom = HeldFrom()

fun AppState.hold(item: Item, from: HeldFrom = HeldFrom()) { heldFrom = from; actionsFor = item }

private const val ARTIST = "MusicArtist"
private const val PLAYLIST = "Playlist"

/** Held on a phone, it has the menu of music and not that of a film. */
internal val Item.isMusic: Boolean get() = isAudio || isAlbum || type in setOf(ARTIST, "MusicGenre", PLAYLIST)

/** The songs of what is held, in the order to play them. */
internal suspend fun AppState.songsOf(held: Item, from: HeldFrom): List<Item> {
    if (held.isAudio) return listOf(held)
    from.songs?.let { return it }
    val mac = server ?: return emptyList()
    val userId = session?.userId ?: return emptyList()
    return when (held.type) {
        ARTIST -> mac.tracks(userId, null, 0, 500, TrackOrder.Album.sortBy, artistId = (from.ids ?: listOf(held.id)).joinToString(","))
        PLAYLIST -> mac.playlistItems(userId, held.id).filter { it.isAudio && !hides(it.libraryId) }
        "MusicGenre" -> mac.tracks(userId, from.library ?: musicLibrary?.id, 0, 500, TrackOrder.Album.sortBy, narrowed = MusicChoice(genre = held.name).asked)
        else -> mac.tracks(userId, held.id, 0, 500, BY_DISC)
    }
}

/** What can be done with a song, an album, an artist, a genre or a playlist that is held. */
@Composable
internal fun MusicMenu(state: AppState, item: Item) {
    val from = remember(item) { heldFrom }
    var adding by remember(item.id) { mutableStateOf(false) }
    // The page's own copy may be from before the last star.
    val starred by produceState(item.favorite, item.id) {
        val server = state.server ?: return@produceState
        if (hasStar(item)) tryTo { server.item(state.session?.userId.orEmpty(), item.id) }.onSuccess { value = it.favorite }
    }
    fun close() { state.actionsFor = null }
    fun act(work: suspend () -> Unit) { close(); state.act(work) }
    /** Nothing, if the room was shut before the songs came. */
    fun withSongs(work: suspend (List<Item>) -> Unit) {
        val shut = state.timesShut
        act {
            val songs = state.songsOf(item, from)
            if (songs.isEmpty()) Notice.show("There are no songs in ${item.name}.") else if (state.timesShut == shut) work(songs)
        }
    }
    if (adding) return MenuList(emptyList()) {
        Playlists(state) { name, put -> withSongs { songs -> put(songs.map { it.id }); state.changes++; Notice.show("Added to $name") } }
    }
    val library = item.libraryId ?: from.library ?: state.musicLibrary?.id
    val at = from.queueAt
    val isOn = at != null && at == Music.queue.at

    val playing = buildList {
        if (!item.isAudio) {
            add(MenuEntry("Play", Icons.Default.PlayArrow) { withSongs { state.listen(it) } })
            add(MenuEntry("Shuffle", Icons.Default.Shuffle) { withSongs { state.listen(it.shuffled()) } })
        }
        if (at != null) {
            if (!isOn && at != Music.queue.at + 1) add(MenuEntry("Play Next", Icons.AutoMirrored.Filled.PlaylistPlay) {
                close(); Music.move(at, Music.queue.at + if (at > Music.queue.at) 1 else 0) })
            if (!isOn && at != Music.queue.songs.lastIndex) add(MenuEntry("Play Last", Icons.AutoMirrored.Filled.QueueMusic) {
                close(); Music.move(at, Music.queue.songs.lastIndex) })
        } else {
            add(MenuEntry("Play Next", Icons.AutoMirrored.Filled.PlaylistPlay) {
                withSongs { Music.add(state.app, state.server, it, state.roomOpen, next = true); Notice.show("Playing Next") } })
            add(MenuEntry("Play Last", Icons.AutoMirrored.Filled.QueueMusic) {
                withSongs { Music.add(state.app, state.server, it, state.roomOpen, next = false); Notice.show("Playing Last") } })
        }
    }
    val keeping = buildList {
        if (!item.onPhone && item.type != PLAYLIST) add(MenuEntry("Add to Playlist…", Icons.AutoMirrored.Filled.PlaylistAdd) { adding = true })
        if (hasStar(item)) add(MenuEntry(if (starred) "Remove from Favourites" else "Add to Favourites", if (starred) Icons.Default.StarBorder else Icons.Default.Star) {
            act { state.star(item, !starred) } })
        val playlist = (state.top as? Screen.Playlist)?.takeIf { item.isAudio && at == null }
        if (playlist != null) add(MenuEntry("Remove from Playlist", Icons.Outlined.RemoveCircleOutline) {
            act { state.server?.removeFromPlaylist(playlist.id, item.id); state.changes++; Notice.show("Removed from ${playlist.name}") } })
        if (at != null && !isOn) add(MenuEntry("Remove from Queue", Icons.Outlined.RemoveCircleOutline) { close(); Music.remove(at) })
    }
    val going = buildList {
        if (item.onPhone || item.type == PLAYLIST) return@buildList
        item.albumId?.takeIf { item.isAudio && state.top != Screen.Album(it) }?.let { album ->
            add(MenuEntry("Go to Album", Icons.Default.Album) { close(); state.push(Screen.Album(album)) }) }
        val artist = item.albumArtist ?: item.artists.firstOrNull()
        if (library != null && artist != null && (item.isAudio || item.isAlbum) && (state.top as? Screen.Artist)?.artist?.name != artist)
            add(MenuEntry("Go to Artist", Icons.Default.Person) { act { state.openArtistOf(item, library) } })
        if (library != null && item.type != "MusicGenre") add(MenuEntry("Play More Like This", Icons.Default.Radio) {
            act {
                when {
                    isOn -> state.goOnLike(item, library)
                    item.isAudio -> state.listen(listOf(item) + state.server?.radio(library, MusicStation.Like(item.id), listOf(item.id)).orEmpty())
                    else -> state.tune(library, MusicStation.Like(item.id), item.name)
                }
            }
        })
    }
    val ending = buildList {
        if (isOn) add(MenuEntry("Close Player", Icons.Default.Close) { close(); Music.stop() })
        if (item.type == PLAYLIST) add(MenuEntry("Delete Playlist…", Icons.Default.Delete, red = true) {
            close()
            state.question = Question("Delete ${item.name}?", "Its songs stay in your library.", "Delete") {
                state.act { state.server?.removeFromLibrary(item.id); state.changes++; Notice.show("Deleted") }
            }
        })
    }
    MenuList(listOf(playing, keeping, going, ending)) { Held(state, item, from) }
}

private fun hasStar(item: Item) = (item.isAudio || item.isAlbum) && !item.onPhone

/** What is held, above its menu: its cover, its name, and whose it is. */
@Composable
private fun Held(state: AppState, item: Item, from: HeldFrom) = Column(Modifier.width(180.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surface),
    horizontalAlignment = Alignment.CenterHorizontally) {
    val picture = from.picture ?: when {
        item.isAudio || item.onPhone -> cover(item, state.server, 500)
        item.isAlbum || item.type == PLAYLIST -> state.server?.imageUrl(item.id, "Primary", item.primaryTag, 500)
        else -> state.server?.let { faceOf(item, it, 500) }
    }
    if (item.type == ARTIST) Portrait(item.name, picture as? String, Modifier.padding(top = 14.dp).size(140.dp), IosType.title)
    else AlbumArt(picture, Modifier.fillMaxWidth(), 0.dp)
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Text(item.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val by = if (item.isAudio) item.artistLine else item.albumArtist.orEmpty()
        if (by.isNotEmpty()) Text(by, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The playlists there are, and a field to name a new one. [add] is given the one chosen, and the way to put songs in it. */
@Composable
private fun Playlists(state: AppState, add: (name: String, put: suspend (List<String>) -> Unit) -> Unit) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    var held by remember { mutableStateOf<Result<List<Item>>?>(null) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { held = tryTo { state.visible(server.playlists(userId)) } }
    fun make() {
        val called = name.trim().ifEmpty { return }
        add(called) { ids -> server.newPlaylist(called, ids, state.roomOpen) }
    }
    Column(Modifier.width(300.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceRaised).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Text("Add to Playlist", style = IosType.headline, color = Palette.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LField(name, { name = it }, Modifier.weight(1f), hint = "New Playlist", done = ::make)
            LButton(::make, enabled = name.isNotBlank()) { Text("Add") }
        }
        held?.onFailure { Text(it.inWords(), style = IosType.footnote, color = Palette.textSecondary) }
        held?.getOrNull()?.forEach { list ->
            Row(Modifier.fillMaxWidth().clickable { add(list.name) { ids -> server.addToPlaylist(list.id, ids) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(list.name, Modifier.weight(1f), style = IosType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                list.childCount?.let { Text(counted(it, "title"), style = IosType.footnote, color = Palette.textMuted) }
            }
        }
    }
}
