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
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.topArtists
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosType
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
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.line
import app.lumiere.android.ui.wayIn

// Top 10 Artists, and the genres: their cards and their pages. A TV's and a phone's, side by side.

/** The picture an artist or a genre stands for: its own photo, else the album the Mac named for it. */
private fun faceOf(item: Item, server: Server, size: Int): String? =
    if (item.primaryTag != null) server.imageUrl(item.id, "Primary", item.primaryTag, size)
    else item.albumId?.let { server.imageUrl(it, "Primary", null, size) }

/** The sizes a ranked artist is drawn at. */
private class Rank(val photo: Dp, val number: TextUnit, val gap: Dp, val initials: TextStyle, val name: TextStyle)

@Composable
private fun Ranked(place: Int, artist: Item, server: Server, r: Rank, row: Modifier = Modifier, photo: Modifier = Modifier) {
    Row(row, verticalAlignment = Alignment.Bottom) {
        Text("$place", modifier = Modifier.padding(end = 2.dp),
            style = TextStyle(fontSize = r.number, lineHeight = r.number, fontWeight = FontWeight.Black, color = Palette.textPrimary.copy(alpha = 0.18f)))
        Column(Modifier.width(r.photo), horizontalAlignment = Alignment.CenterHorizontally) {
            Portrait(artist.name, faceOf(artist, server, 300), Modifier.size(r.photo).then(photo), r.initials)
            Spacer(Modifier.height(r.gap))
            Text(artist.name, style = r.name, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun AppState.openRanked(artist: Item, libraryId: String) = push(Screen.Artist(artist, libraryId,
    imageId = if (artist.primaryTag != null) artist.id else artist.albumId, imageTag = artist.primaryTag))

private const val RANKED_BY = "By plays, then by how much of each you have"

/** Across the head of the Albums tab on a TV, with the name of what follows. Nothing while it is unanswered: the albums say why. */
@Composable
fun TopArtistsRow(state: AppState, server: Server, libraryId: String, onFocused: () -> Unit) {
    val artists = answer("top artists") { server.topArtists(libraryId) }.value.orEmpty()
    if (artists.isEmpty()) return
    val sizes = Rank(140.dp, 96.sp, 6.dp, TvType.title, MaterialTheme.typography.titleMedium)
    val first = remember { WayIn() }
    val heading = TvType.title.copy(fontSize = 22.sp)
    Column(Modifier.acrossThePage()) {
        Text("Top 10 Artists", Modifier.padding(horizontal = TvSpace.margin), style = heading)
        Text(RANKED_BY, Modifier.padding(horizontal = TvSpace.margin), style = MaterialTheme.typography.labelMedium)
        LazyRow(Modifier.entered(first), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(TvSpace.margin, 16.dp)) {
            itemsIndexed(artists, key = { _, a -> a.id }) { i, artist ->
                Ranked(i + 1, artist, server, sizes, photo = (if (i == 0) Modifier.wayIn(first) else Modifier)
                    .focusCard(onFocused, { state.openRanked(artist, libraryId) }, CircleShape, null))
            }
        }
        Text("All Albums", Modifier.padding(horizontal = TvSpace.margin).padding(top = 12.dp), style = heading)
    }
}

@Composable
fun PhoneTopArtists(state: AppState, server: Server, libraryId: String) {
    val artists = answer("top artists") { server.topArtists(libraryId) }.value.orEmpty()
    if (artists.isEmpty()) return
    val sizes = Rank(96.dp, 64.sp, 4.dp, IosType.title, IosType.footnote)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)) {
        Text("Top 10 Artists", style = IosType.title, color = Palette.textPrimary)
        Text(RANKED_BY, style = IosType.footnote, color = Palette.textSecondary)
        LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(artists, key = { _, a -> a.id }) { i, artist ->
                Ranked(i + 1, artist, server, sizes, row = Modifier.iosClick { state.openRanked(artist, libraryId) })
            }
        }
        Text("All Albums", Modifier.padding(top = 22.dp), style = IosType.title, color = Palette.textPrimary)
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
fun PhoneGenreCard(genre: Item, server: Server, onClick: () -> Unit) = Genre(genre, server, IosType.headline, Modifier.iosClick(onClick))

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
            if (tv) SquareCard(album, server, open) else AlbumCard(album, server, album.albumArtist, open)
        }
    }
}
