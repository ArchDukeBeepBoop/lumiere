package app.lumiere.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicShelf
import app.lumiere.android.api.MusicStation
import app.lumiere.android.api.Server
import app.lumiere.android.api.artists
import app.lumiere.android.api.inWords
import app.lumiere.android.api.musicShelf
import app.lumiere.android.api.radio
import app.lumiere.android.api.topArtists
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.NothingHere
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.SteeredList
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.WhileSeen
import app.lumiere.android.ui.acrossThePage
import app.lumiere.android.ui.cards.Disc
import app.lumiere.android.ui.cards.posterColour
import app.lumiere.android.ui.endsAtRight
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.iosHold
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.wayIn
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The music page's front: stations, what has been playing, the Top 10s, what is new and what has not been heard. The Mac's, in its order. */
class ListenPage(private val server: Server, private val library: String) {
    var shelves by mutableStateOf<Map<MusicShelf, List<Item>>>(emptyMap())
        private set
    var artists by mutableStateOf<List<Item>>(emptyList())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Every row has answered, or said why not. */
    var asked by mutableStateOf(false)
        private set

    /** Asked for side by side. A row with no answer keeps what it had. */
    suspend fun load() {
        var trouble: String? = null
        coroutineScope {
            for (shelf in MusicShelf.entries) launch {
                tryTo { server.musicShelf(library, shelf) }.onSuccess { shelves = shelves + (shelf to it) }.onFailure { trouble = it.inWords() }
            }
            launch { tryTo { server.topArtists(library) }.onSuccess { artists = it } }
        }
        problem = trouble.takeIf { shelves.isEmpty() }
        asked = true
    }

    fun of(shelf: MusicShelf): List<Item> = shelves[shelf].orEmpty()
    val isEmpty: Boolean get() = asked && problem == null && artists.isEmpty() && shelves.values.all { it.isEmpty() }
}

/** Music without end from the library: press one and it plays. */
internal class Station(val name: String, val line: String, val icon: ImageVector, val of: MusicStation)

internal val STATIONS: List<Station> = listOf(
    Station("Your Mix", "Like what you play", Icons.Default.GraphicEq, MusicStation.You),
    Station("Not Played Yet", "Songs you own and haven't heard here", Icons.Default.HourglassEmpty, MusicStation.Unplayed),
    Station("Everything", "Your whole library", Icons.Default.Shuffle, MusicStation.Library),
) + (2020 downTo 1970 step 10).map { Station("${it}s", "Songs from the decade", Icons.Default.CalendarToday, MusicStation.Decade(it)) }

/** Plays songs that go with [station]. */
suspend fun AppState.tune(library: String, station: MusicStation, name: String) {
    val songs = server?.radio(library, station).orEmpty()
    if (songs.isEmpty()) Notice.show("There are no songs for $name.") else listen(songs)
}

/** [song] plays on, and songs that go with it follow in place of the rest of the queue. */
internal suspend fun AppState.goOnLike(song: Item, library: String) {
    val more = server?.radio(library, MusicStation.Like(song.id), listOf(song.id)).orEmpty()
    if (Music.current?.id != song.id) return
    if (more.isEmpty()) Notice.show("There are no songs like this one.") else { Music.goOnWith(more); Notice.show("Songs like this one play next") }
}

/** The page of who [song] is by, with their guests' entries folded in as in the list of artists. */
internal suspend fun AppState.openArtistOf(song: Item, library: String) {
    val name = song.albumArtist ?: song.artists.firstOrNull() ?: return
    val found = server?.artists(session?.userId ?: return, library, 0, 5000).orEmpty().let(ArtistGroups::group)
    val who = found.firstOrNull { it.item.name.equals(name, ignoreCase = true) } ?: found.firstOrNull { it.item.name.equals(ArtistGroups.lead(name), ignoreCase = true) }
    if (who == null) Notice.show("There is no page for $name.") else push(Screen.Artist(who.item, library, who.ids, who.imageId, who.imageTag))
}

/** The page's rows, the same on a phone and on a TV: only how each is drawn differs. */
@Composable
internal fun rememberListen(server: Server, library: String): ListenPage {
    val page = kept("listen") { ListenPage(server, library) }
    // A song counted while the page is open belongs on it.
    WhileSeen(page, Music.current?.id) { page.load() }
    return page
}

/** The wide rows, by name, each with the albums it holds. */
private val RECORDS = listOf(MusicShelf.Added to "Recently Added", MusicShelf.Rediscover to "Not Played Yet")

/** Everything on the front page, on a phone: one line of the grid for each row. */
@Composable
internal fun PhoneListen(state: AppState, server: Server, library: String) {
    val page = rememberListen(server, library)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        page.problem?.let { Unanswered(it) { state.act { page.load() } } }
        if (page.isEmpty) NothingHere("Songs you add on the Mac show up here.")
        else PhoneShelf("Stations", "Endless music from your own library") {
            items(STATIONS, key = { it.name }) { s -> StationCard(s, Modifier.iosClick { state.act { state.tune(library, s.of, s.name) } }) }
        }
        PhoneRecords(state, server, "Recently Played", null, page.of(MusicShelf.Played))
        page.of(MusicShelf.TopSongs).takeIf { it.isNotEmpty() }?.let { songs ->
            Column {
                Text("Top 10 Songs", style = IosType.title, color = Palette.textPrimary)
                songs.forEachIndexed { i, song ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.width(30.dp), style = IosType.title, color = Palette.textMuted)
                        Box(Modifier.weight(1f)) { SongRow(state, song, art = true) { state.listen(songs, i) } }
                    }
                }
            }
        }
        PhoneTopAlbums(state, server, page.of(MusicShelf.TopAlbums))
        PhoneTopArtists(state, server, library, page.artists)
        for ((shelf, name) in RECORDS) PhoneRecords(state, server, name, "A different handful every day".takeIf { shelf == MusicShelf.Rediscover }, page.of(shelf))
    }
}

@Composable
internal fun PhoneShelf(name: String, note: String?, cards: LazyListScope.() -> Unit) = Column(Modifier.fillMaxWidth()) {
    Text(name, style = IosType.title, color = Palette.textPrimary)
    note?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary) }
    val gutter = LocalFormFactor.current.gutter
    LazyRow(Modifier.acrossThePage(gutter).padding(top = 8.dp), contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp), content = cards)
}

@Composable
private fun PhoneRecords(state: AppState, server: Server, name: String, note: String?, albums: List<Item>) {
    if (albums.isNotEmpty()) PhoneShelf(name, note) {
        items(albums, key = { it.id }) { album -> Record(album, server, 132.dp, state.settings.variedShelves, IosType.footnote, Modifier.iosHold({ state.hold(album) }) { state.push(Screen.Album(album.id)) }) }
    }
}

/** An album standing before its own record, which shows at the right. [whole]: the sleeve alone. */
@Composable
internal fun Record(album: Item, server: Server, side: Dp, varied: Boolean, words: TextStyle, press: Modifier) = Column(Modifier.width(if (varied) side * 1.24f else side)) {
    Box(press) {
        if (varied) Disc(posterColour(album, server), Modifier.padding(start = side * 0.27f, top = side * 0.03f).size(side * 0.94f))
        AlbumArt(server.imageUrl(album.id, "Primary", album.primaryTag, 400), Modifier.width(side), 6.dp, album.name)
    }
    Text(album.name, Modifier.padding(top = 8.dp), style = words, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    (album.albumArtist ?: album.year?.toString())?.let { Text(it, style = words, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
internal fun StationCard(s: Station, press: Modifier) = Row(press.width(214.dp).height(72.dp).background(Palette.surface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(s.icon, null, Modifier.size(24.dp), tint = Palette.accent)
    Column {
        Text(s.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 1)
        Text(s.line, style = IosType.caption, color = Palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The front page on a TV. Each row comes to one line, as Home's do, and going along or about in one moves nothing. */
@Composable
internal fun TvListen(state: AppState, server: Server, library: String, tabs: FocusRequester) {
    val page = rememberListen(server, library)
    val list = rememberLazyListState()
    /** The row the remote is in, by name: one that comes in above it changes its number. */
    var at by remember { mutableStateOf<String?>(null) }
    val rows = buildList<Pair<String, @Composable () -> Unit>> {
        page.problem?.let { why -> add("Trouble" to { Unanswered(why) { state.act { page.load() } } }) }
        if (page.isEmpty) add("Nothing" to { NothingHere("Songs you add on the Mac show up here.") })
        else add("Stations" to { TvShelf("Stations", "Endless music from your own library", STATIONS, { it.name }) { s, on ->
            StationCard(s, on.focusCard { state.act { state.tune(library, s.of, s.name) } })
        } })
        fun records(name: String, note: String?, albums: List<Item>) {
            if (albums.isNotEmpty()) add(name to { TvShelf(name, note, albums, { it.id }) { album, on ->
                Record(album, server, 150.dp, state.settings.variedShelves, TvType.meta, on.focusCard { state.push(Screen.Album(album.id)) })
            } })
        }
        records("Recently Played", null, page.of(MusicShelf.Played))
        val songs = page.of(MusicShelf.TopSongs)
        if (songs.isNotEmpty()) add("Top Songs" to { Box(Modifier.acrossThePage()) { TvSongs("Top 10 Songs", songs, server, numbered = true) { state.listen(songs, it) } } })
        if (page.of(MusicShelf.TopAlbums).isNotEmpty()) add("Top Albums" to { TvTopAlbums(state, server, page.of(MusicShelf.TopAlbums)) {} })
        if (page.artists.isNotEmpty()) add("Top Artists" to { TvTopArtists(state, server, library, page.artists) {} })
        for ((shelf, name) in RECORDS) records(name, "A different handful every day".takeIf { shelf == MusicShelf.Rediscover }, page.of(shelf))
    }
    SteeredList(list, rows.indexOfFirst { it.first == at }.takeIf { it >= 0 }, landing = 0f)
    BackToTop(tabs, { list.firstVisibleItemIndex > 0 }) { list.scrollToItem(0) }
    SteeredPage {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = TvSpace.margin, end = TvSpace.margin, bottom = 240.dp)) {
            for ((name, draw) in rows) item(name) { Box(Modifier.onFocusChanged { if (it.hasFocus) at = name }) { draw() } }
        }
    }
}

/** Ten songs at most, in two columns: they stand on the page all at once, and the remote goes about in them without moving it. */
@Composable
internal fun TvSongs(name: String, songs: List<Item>, server: Server, numbered: Boolean, play: (Int) -> Unit) = Column(Modifier.fillMaxWidth()) {
    ShelfName(name, null)
    Row(Modifier.endsAtRight().padding(start = TvSpace.margin - 12.dp, end = TvSpace.margin - 12.dp, top = 6.dp), Arrangement.spacedBy(20.dp)) {
        for (from in listOf(0, 5)) Column(Modifier.weight(1f)) {
            songs.drop(from).take(5).forEachIndexed { i, song ->
                TrackRow(song, server, showArt = true, place = (from + i + 1).takeIf { numbered }, margin = 12.dp) { play(from + i) }
            }
        }
    }
}

@Composable
internal fun ShelfName(name: String, note: String?) = Column(Modifier.padding(start = TvSpace.margin, top = 18.dp)) {
    Text(name, style = TvType.row)
    note?.let { Text(it, style = TvType.meta) }
}

/** A named row that the remote enters at its first card, or at the one it left. [margins]: those of the list it stands in. */
@Composable
internal fun <T> TvShelf(name: String, note: String?, held: List<T>, key: (T) -> Any, margins: Dp = TvSpace.margin, card: @Composable (T, Modifier) -> Unit) = Column(Modifier.acrossThePage(margins)) {
    val first = remember { WayIn() }
    ShelfName(name, note)
    LazyRow(Modifier.entered(first), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(TvSpace.margin, 14.dp)) {
        itemsIndexed(held, key = { _, it -> key(it) }) { i, it -> card(it, if (i == 0) Modifier.wayIn(first) else Modifier) }
    }
}
