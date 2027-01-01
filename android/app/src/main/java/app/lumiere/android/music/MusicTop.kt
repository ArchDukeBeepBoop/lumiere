package app.lumiere.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicShelf
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.musicShelf
import app.lumiere.android.api.topArtists
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Numbered
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.acrossThePage
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.initials
import app.lumiere.android.ui.iosHold
import app.lumiere.android.ui.line
import app.lumiere.android.ui.wayIn

// The Top 10s, and the genres: their cards and their pages. A TV's and a phone's, side by side.

/** The picture an artist or a genre stands for: its own photo, else the album the Mac named for it. */
internal fun faceOf(item: Item, server: Server, size: Int): String? =
    if (item.primaryTag != null) server.imageUrl(item.id, "Primary", item.primaryTag, size)
    else item.albumId?.let { server.imageUrl(it, "Primary", null, size) }

/** The sizes one of a Top 10 is drawn at. */
private class Rank(val picture: Dp, val number: TextUnit, val gap: Dp, val initials: TextStyle, val name: TextStyle)

private val phoneRank = Rank(96.dp, 64.sp, 4.dp, IosType.title, IosType.footnote)
@Composable private fun tvRank() = Rank(140.dp, 96.sp, 6.dp, TvType.title, MaterialTheme.typography.titleMedium)

/** Its number, large and faint, then an artist's photo or an album's sleeve, with the name under it. */
@Composable
private fun Ranked(place: Int, item: Item, server: Server, r: Rank, row: Modifier = Modifier, picture: Modifier = Modifier) {
    Row(row, verticalAlignment = Alignment.Bottom) {
        Text("$place", modifier = Modifier.padding(end = 2.dp),
            style = TextStyle(fontSize = r.number, lineHeight = r.number, fontWeight = FontWeight.Black, color = Palette.textPrimary.copy(alpha = 0.18f)))
        Column(Modifier.width(r.picture), horizontalAlignment = Alignment.CenterHorizontally) {
            if (item.type == ALBUM) AlbumArt(server.imageUrl(item.id, "Primary", item.primaryTag, 300), Modifier.size(r.picture).then(picture), name = item.name)
            else Portrait(item.name, faceOf(item, server, 300), Modifier.size(r.picture).then(picture), r.initials)
            Spacer(Modifier.height(r.gap))
            Text(item.name, style = r.name, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val ALBUM = "MusicAlbum"

private fun AppState.openRanked(artist: Item, libraryId: String) = push(Screen.Artist(artist, libraryId,
    imageId = if (artist.primaryTag != null) artist.id else artist.albumId, imageTag = artist.primaryTag))

private const val ARTISTS_BY = "By plays, then by how much of each you have"
private const val ALBUMS_BY = "By plays, then favourites, then how much of each you have"

/** The ten [held], for a page that has them: nothing while there are none. [onHere]: the remote is on one. */
@Composable
private fun TvTop(name: String, by: String, held: List<Item>, server: Server, onHere: () -> Unit, open: (Item) -> Unit) {
    if (held.isEmpty()) return
    val sizes = tvRank()
    val first = remember { WayIn() }
    Column(Modifier.acrossThePage()) {
        ShelfName(name, by)
        Numbered {
            LazyRow(Modifier.entered(first), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(TvSpace.margin, 16.dp)) {
                itemsIndexed(held, key = { _, it -> it.id }) { i, it ->
                    Ranked(i + 1, it, server, sizes, picture = (if (i == 0) Modifier.wayIn(first) else Modifier)
                        .focusCard(onHere, { open(it) }, if (it.type == ALBUM) RoundedCornerShape(8.dp) else CircleShape, null))
                }
            }
        }
    }
}

@Composable
private fun PhoneTop(state: AppState, name: String, by: String, held: List<Item>, server: Server, library: String?, open: (Item) -> Unit) {
    if (held.isNotEmpty()) PhoneShelf(name, by) {
        itemsIndexed(held, key = { _, it -> it.id }) { i, it -> Ranked(i + 1, it, server, phoneRank, row = Modifier.iosHold({ state.hold(it, HeldFrom(library)) }) { open(it) }) }
    }
}

@Composable
internal fun TvTopArtists(state: AppState, server: Server, library: String, artists: List<Item>, onHere: () -> Unit) =
    TvTop("Top 10 Artists", ARTISTS_BY, artists, server, onHere) { state.openRanked(it, library) }

@Composable
internal fun TvTopAlbums(state: AppState, server: Server, albums: List<Item>, onHere: () -> Unit) =
    TvTop("Top 10 Albums", ALBUMS_BY, albums, server, onHere) { state.push(Screen.Album(it.id)) }

@Composable
internal fun PhoneTopArtists(state: AppState, server: Server, library: String, artists: List<Item>) =
    PhoneTop(state, "Top 10 Artists", ARTISTS_BY, artists, server, library) { state.openRanked(it, library) }

@Composable
internal fun PhoneTopAlbums(state: AppState, server: Server, albums: List<Item>) =
    PhoneTop(state, "Top 10 Albums", ALBUMS_BY, albums, server, null) { state.push(Screen.Album(it.id)) }

/** What heads a tab of all of them: its own Top 10, unanswered nothing, then the name of what follows. */
@Composable
internal fun TopOf(state: AppState, server: Server, library: String, artists: Boolean, onHere: () -> Unit = {}) {
    val held = answer(if (artists) "top artists" else "top albums") { if (artists) server.topArtists(library) else server.musicShelf(library, MusicShelf.TopAlbums) }.value.orEmpty()
    if (held.isEmpty()) return
    val tv = LocalFormFactor.current.isTv
    Column(if (tv) Modifier else Modifier.padding(vertical = 8.dp)) {
        when {
            tv && artists -> TvTopArtists(state, server, library, held, onHere)
            tv -> TvTopAlbums(state, server, held, onHere)
            artists -> PhoneTopArtists(state, server, library, held)
            else -> PhoneTopAlbums(state, server, held)
        }
        val rest = if (artists) "All Artists" else "All Albums"
        if (tv) Box(Modifier.acrossThePage()) { ShelfName(rest, null) } else Text(rest, Modifier.padding(top = 22.dp), style = IosType.title, color = Palette.textPrimary)
    }
}

/** A genre: one of its albums, with its name across the foot. */
@Composable
private fun Genre(genre: Item, server: Server, name: TextStyle, modifier: Modifier) {
    Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Palette.surfaceRaised), contentAlignment = Alignment.BottomStart) {
        Cover(faceOf(genre, server, 480), null, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
        Text(genre.name, style = name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp))
    }
}

@Composable
fun GenreCard(genre: Item, server: Server, onClick: () -> Unit) =
    Genre(genre, server, TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold), Modifier.focusCard(onClick))

@Composable
fun PhoneGenreCard(genre: Item, server: Server, hold: () -> Unit, onClick: () -> Unit) = Genre(genre, server, IosType.headline, Modifier.iosHold(hold, onClick))

/** One genre's albums. */
@Composable
fun MusicGenreScreen(state: AppState, name: String, libraryId: String, tv: Boolean) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val albums = answer("albums") { server.albums(userId, libraryId, 0, 500, genre = name) }
    val side = if (tv) TvSpace.margin else 16.dp
    val gap = if (tv) TvSpace.cardGap else 14.dp
    LazyVerticalGrid(GridCells.Fixed(if (tv) 6 else coversAcross()), Modifier.fillMaxSize().background(if (tv) Palette.ground else Palette.canvas),
        contentPadding = PaddingValues(start = side, end = side, top = if (tv) 48.dp else 0.dp, bottom = 110.dp),
        horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap + 4.dp)) {
        line { if (tv) Text(name, style = TvType.title, color = Palette.textPrimary) else IosLargeTitle(name, 0.dp) }
        albums.problem?.let { line { Unanswered(it, again = albums::again) } }
        if (albums.value?.isEmpty() == true) line { Text("No albums in $name.", color = Palette.textSecondary) }
        items(albums.value.orEmpty(), key = { it.id }) { album ->
            val open = { state.push(Screen.Album(album.id)) }
            if (tv) SquareCard(album, server, open) else AlbumCard(state, album, server, album.albumArtist, open)
        }
    }
}
