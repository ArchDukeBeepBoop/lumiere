package app.lumiere.android.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicStation
import app.lumiere.android.ui.Follow
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.leftSideways
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.rememberTvScroll
import app.lumiere.android.ui.wayIn

/** An album on a TV: the cover, title and buttons held on the left, the songs on the right. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(state: AppState, id: String) {
    if (!LocalFormFactor.current.isTv) { PhoneAlbumScreen(state, id); return }
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val page = answer("album") { server.albumPage(userId, id) }
    val album = page.value?.album
    val songs = page.value?.songs.orEmpty()
    val play = remember { FocusRequester() }
    StartOn(play)
    BoxWithConstraints(Modifier.fillMaxSize().pageGround()) {
        // The song's bar takes some of the page's height, and the buttons under the cover keep theirs.
        val side = (maxHeight - 72.dp - 170.dp).coerceIn(120.dp, 260.dp)
        Row(Modifier.fillMaxSize().padding(horizontal = TvSpace.margin, vertical = 36.dp), Arrangement.spacedBy(44.dp)) {
            Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AlbumArt(server.imageUrl(id, "Primary", album?.primaryTag, 520), Modifier.size(side), 10.dp, open = true)
                Text(album?.name.orEmpty(), style = TvType.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (album != null) Text(listOfNotNull(album.albumArtist, album.year?.toString(), counted(songs.size, "song")).joinToString(" · "), style = TvType.meta)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LButton(onClick = { state.listen(songs) }, modifier = Modifier.focusRequester(play)) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Text("Play")
                    }
                    LButton(primary = false, onClick = { state.listen(songs.shuffled()) }) { Text("Shuffle") }
                    album?.libraryId?.let { library -> LButton(primary = false, onClick = { state.act { state.tune(library, MusicStation.Like(id), album.name) } }) { Text("Radio") } }
                }
            }
            page.problem?.let { Unanswered(it, again = page::again) }
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
                LazyColumn(Modifier.fillMaxSize().leftSideways(), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
                    itemsIndexed(songs, key = { _, song -> song.id }) { i, song ->
                        TrackRow(song, server, showArt = false, margin = 12.dp) { state.listen(songs, i) }
                    }
                }
            }
        }
    }
}

/** An artist on a TV: their photo and name, Top Songs, their albums as a row, then every song they are on. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(state: AppState, artist: Item, libraryId: String, ids: List<String> = listOf(artist.id),
                 imageId: String? = artist.id, imageTag: String? = artist.primaryTag) {
    if (!LocalFormFactor.current.isTv) { PhoneArtistScreen(state, artist, libraryId, ids, imageId, imageTag); return }
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val page = answer("artist") { server.artistPage(userId, libraryId, ids) }
    val (top, albums, songs) = page.value.let { Triple(it?.top.orEmpty(), it?.albums.orEmpty(), it?.songs.orEmpty()) }
    val shuffle = remember { FocusRequester() }
    StartOn(shuffle)
    fun LazyListScope.songs(list: List<Item>, prefix: String) = itemsIndexed(list, key = { _, song -> prefix + song.id }) { i, song ->
        TrackRow(song, server, showArt = true) { state.listen(list, i) }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
        LazyColumn(Modifier.fillMaxSize().pageGround(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Row(Modifier.padding(start = TvSpace.margin, end = TvSpace.margin, top = 36.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Portrait(artist.name, imageId?.let { server.imageUrl(it, "Primary", imageTag, 300) }, Modifier.size(120.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(artist.name, style = TvType.title)
                        Text(listOfNotNull(albums.takeIf { it.isNotEmpty() }?.let { counted(it.size, "album") },
                            songs.takeIf { it.isNotEmpty() }?.let { counted(it.size, "song") }).joinToString(" · "), style = TvType.meta)
                    }
                    LButton(onClick = { state.listen(songs.shuffled()) }, modifier = Modifier.focusRequester(shuffle)) { Text("Shuffle") }
                    LButton(primary = false, onClick = { state.act { state.tune(libraryId, MusicStation.Like(artist.id), artist.name) } }) { Text("Radio") }
                }
            }
            page.problem?.let { item { Unanswered(it, again = page::again) } }
            if (top.isNotEmpty()) item { Heading("Top Songs") }
            songs(top, "top ")
            if (albums.isNotEmpty()) item {
                Heading("Albums")
                val first = remember { WayIn() }
                LazyRow(Modifier.entered(first), contentPadding = PaddingValues(horizontal = TvSpace.margin, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    itemsIndexed(albums, key = { _, it -> it.id }) { i, album ->
                        Box(Modifier.width(140.dp).then(if (i == 0) Modifier.wayIn(first) else Modifier)) { SquareCard(album, server) { state.push(Screen.Album(album.id)) } }
                    }
                }
            }
            if (songs.isNotEmpty()) item { Heading("All Songs") }
            songs(songs, "")
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = TvType.row, modifier = Modifier.padding(start = TvSpace.margin, top = 20.dp, bottom = 4.dp))
