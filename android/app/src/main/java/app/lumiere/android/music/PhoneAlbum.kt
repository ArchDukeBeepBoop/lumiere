package app.lumiere.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicStation
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.minutesInWords
import app.lumiere.android.star
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosCircle
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.heroHeight
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.pageGround
import coil.compose.AsyncImage

/** An album on a phone: the cover, whose it is, Play and Shuffle, then its songs by number. */
@Composable
fun PhoneAlbumScreen(state: AppState, id: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val page = answer("album") { server.albumPage(userId, id) }
    val album = page.value?.album
    val songs = page.value?.songs.orEmpty()
    LazyColumn(Modifier.fillMaxSize().pageGround(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AlbumArt(server.imageUrl(id, "Primary", album?.primaryTag, 800), Modifier.width(260.dp).shadow(18.dp, RoundedCornerShape(10.dp)), 10.dp, open = true)
                if (album == null) return@Column
                Spacer(Modifier.height(14.dp))
                Text(album.name, style = IosType.title, color = Palette.textPrimary, textAlign = TextAlign.Center, maxLines = 2)
                album.albumArtist?.let {
                    Text(it, style = IosType.title.copy(fontWeight = FontWeight.Normal), color = Palette.accent, textAlign = TextAlign.Center, maxLines = 1)
                }
                IosCaption(listOfNotNull(album.genres.firstOrNull(), album.year?.toString()).joinToString(" · "))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayAndShuffle({ state.listen(songs) }, { state.listen(songs.shuffled()) }, Modifier.weight(1f))
                    RadioButton(state, album.libraryId, id, album.name)
                    val starred = album.favorite
                    IosCircle(if (starred) Icons.Default.Star else Icons.Default.StarBorder, if (starred) "Remove from Favourites" else "Add to Favourites",
                        { state.act { state.star(album, !starred); page.value = AlbumPage(album.copy(favorite = !starred), songs) } },
                        size = 46, tint = Palette.accent)
                }
            }
        }
        page.problem?.let { item { Unanswered(it, again = page::again) } }
        itemsIndexed(songs, key = { _, song -> song.id }) { i, song -> SongRow(state, song, art = false) { state.listen(songs, i) } }
        if (songs.isNotEmpty()) item {
            val minutes = (songs.sumOf { it.runtimeTicks ?: 0 } / TICKS_PER_SECOND + 30) / 60
            Text("${counted(songs.size, "song")}, ${minutesInWords(minutes.coerceAtLeast(1))}", style = IosType.footnote, color = Palette.textSecondary,
                modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** An artist on a phone: their photo with their name over its foot, Top Songs, then their albums, newest first. */
@Composable
fun PhoneArtistScreen(state: AppState, artist: Item, libraryId: String, ids: List<String>, imageId: String?, imageTag: String?) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val page = answer("artist") { server.artistPage(userId, libraryId, ids) }
    val top = page.value?.top.orEmpty()
    val albums = page.value?.albums.orEmpty()
    LazyColumn(Modifier.fillMaxSize().pageGround(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(heroHeight(1.15f))) {
                AsyncImage(imageId?.let { server.imageUrl(it, "Primary", imageTag, 900) }, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().background(Palette.surface))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(artist.name, style = IosType.largeTitle, color = Color.White, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    RadioButton(state, libraryId, artist.id, artist.name)
                    Box(Modifier.padding(start = 12.dp).size(52.dp).clip(CircleShape).background(Palette.accent).iosClick { state.listen(page.value?.songs.orEmpty().shuffled()) },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, "Play", tint = Palette.onAccent, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
        page.problem?.let { item { Unanswered(it, again = page::again) } }
        if (top.isNotEmpty()) item { Heading("Top Songs") }
        itemsIndexed(top, key = { _, song -> "top " + song.id }) { i, song ->
            Box(Modifier.padding(horizontal = 16.dp)) { SongRow(state, song, art = true) { state.listen(top, i) } }
        }
        if (albums.isNotEmpty()) item {
            Heading("Albums")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(albums, key = { it.id }) { album ->
                    Box(Modifier.width(150.dp)) { AlbumCard(state, album, server, album.year?.toString()) { state.push(Screen.Album(album.id)) } }
                }
            }
        }
    }
}

/** Endless songs that go with [seed]. */
@Composable
private fun RadioButton(state: AppState, library: String?, seed: String, name: String) {
    if (library != null) IosCircle(Icons.Default.Radio, "Play music like $name", { state.act { state.tune(library, MusicStation.Like(seed), name) } }, size = 46, tint = Palette.accent)
}

@Composable
private fun Heading(text: String) =
    Text(text, style = IosType.title, color = Palette.textPrimary, modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 6.dp))
