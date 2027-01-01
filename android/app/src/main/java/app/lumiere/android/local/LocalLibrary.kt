package app.lumiere.android.local

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.HeldFrom
import app.lumiere.android.music.hold
import app.lumiere.android.music.PlayAndShuffle
import app.lumiere.android.music.SongRow
import app.lumiere.android.music.listen
import app.lumiere.android.ui.Answer
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosChip
import app.lumiere.android.ui.IosCircle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosSegmented
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.ON_DEVICE
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.iosHold
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.line
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.phoneColumns
import app.lumiere.android.ui.wholeLine
import coil.compose.AsyncImage

/**
 * The device's own files as a library: its videos by folder and its music by album, artist or song, each once Android lets
 * Lumiere list them. Files kept elsewhere are chosen through the picker.
 */
@Composable
fun OnThisPhoneScreen(state: AppState) {
    val context = LocalContext.current
    val toWatch = leaveFor(MediaLibrary.VIDEOS)
    val toHear = leaveFor(MediaLibrary.MUSIC)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { state.play(LocalFiles.remember(context, it)) }
    }
    fun choose() = pick.launch(arrayOf("video/*", "audio/*"))
    var music by rememberSaveable { mutableStateOf(false) }
    var by by rememberSaveable { mutableIntStateOf(0) }
    /** The album or the artist opened: its name, and its songs. */
    var opened by kept("opened") { mutableStateOf<Pair<String, List<Item>>?>(null) }
    remember { LocalFiles.also { it.load(context) } }
    val videos = answer("videos", toWatch.given) { if (toWatch.given) MediaLibrary.videos(context) else emptyList() }
    val songs = answer("songs", toHear.given) { if (toHear.given) MediaLibrary.songs(context) else emptyList() }
    // Kept while an album is open, which is left for the place it was in.
    val grid = rememberLazyGridState()
    opened?.let { (title, list) ->
        BackHandler { opened = null }
        SongList(state, title, list) { opened = null }
        return
    }

    LazyVerticalGrid(GridCells.Fixed(phoneColumns()), Modifier.fillMaxSize().pageGround(), grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        line { IosLargeTitle(ON_DEVICE, 0.dp) { IosCircle(Icons.Default.FolderOpen, "Choose a file", ::choose, size = 36) } }
        line { IosSegmented(listOf("Videos", "Music"), if (music) 1 else 0, { music = it == 1 }, Modifier.padding(vertical = 4.dp)) }
        val leave = if (music) toHear else toWatch
        if (!leave.given) line { AskFirst(music, leave, ::choose) }
        else if (music) songs(state, songs, by, onBy = { by = it }) { opened = it }
        else videos(videos) { among, at -> state.play(among[at], among) }
        val recent = LocalFiles.recent.value
        if (recent.isNotEmpty()) {
            line {
                Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Opened from Files", style = IosType.title, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    Text("Clear", style = IosType.body, color = Palette.accent, modifier = Modifier.clickable { LocalFiles.forget(context) })
                }
            }
            items(recent, key = { "recent " + it.uri }, span = { wholeLine() }) { file ->
                Line(file.name, if (file.video) "Video" else "Song", hold = null) { state.play(file) }
            }
        }
    }
}

/** Nothing until it is known; then why not, or that there is none. True when there is something to list. */
private fun <T> LazyGridScope.has(answer: Answer<List<T>>, none: String): Boolean {
    answer.problem?.let { line { Unanswered(it, again = answer::again) } }
    if (answer.value?.isEmpty() == true) line {
        Text(none, style = IosType.body, color = Palette.textSecondary, modifier = Modifier.fillMaxWidth().padding(40.dp), textAlign = TextAlign.Center)
    }
    return !answer.value.isNullOrEmpty()
}

private fun LazyGridScope.videos(videos: Answer<List<PhoneVideo>>, play: (List<LocalEntry>, Int) -> Unit) {
    if (!has(videos, "No videos ${ON_DEVICE.lowercase()}.")) return
    videos.value.orEmpty().groupBy { it.folder }.entries.sortedByDescending { e -> e.value.maxOf { it.added } }.forEach { (folder, list) ->
        line {
            Column(Modifier.padding(top = 14.dp)) {
                Text(folder, style = IosType.title, color = Palette.textPrimary)
                Text(counted(list.size, "video"), style = IosType.footnote, color = Palette.textSecondary)
            }
        }
        val files = list.map { LocalEntry(it.uri, it.name, true) }
        itemsIndexed(list, key = { _, v -> v.uri }) { i, v -> VideoTile(v) { play(files, i) } }
    }
}

private fun LazyGridScope.songs(state: AppState, songs: Answer<List<Item>>, by: Int, onBy: (Int) -> Unit, onOpen: (Pair<String, List<Item>>) -> Unit) {
    if (!has(songs, "No music ${ON_DEVICE.lowercase()}.")) return
    val all = songs.value.orEmpty()
    line {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Albums", "Artists", "Songs").forEachIndexed { i, label -> IosChip(by == i, label) { onBy(i) } }
        }
    }
    when (by) {
        0 -> items(all.groupBy { it.albumId }.values.sortedBy { it.first().album?.lowercase() }, key = { "album " + it.first().albumId }) { album ->
            AlbumTile(album.first(), { state.hold(album.first().copy(name = album.first().album.orEmpty(), type = "MusicAlbum"), HeldFrom(songs = album.sortedBy { it.indexNumber })) }) { onOpen(album.first().album.orEmpty() to album.sortedBy { it.indexNumber }) }
        }
        1 -> items(all.groupBy { it.artistLine }.entries.sortedBy { it.key.lowercase() }, key = { "artist " + it.key },
            span = { wholeLine() }) { (artist, list) ->
            val theirs = list.sortedWith(compareBy({ it.album }, { it.indexNumber }))
            Line(artist, counted(list.size, "song"), { state.hold(list.first().copy(name = artist, type = "MusicArtist"), HeldFrom(songs = theirs)) }) { onOpen(artist to theirs) }
        }
        else -> {
            line { PlayAndShuffle({ state.listen(all) }, { state.listen(all.shuffled()) }) }
            itemsIndexed(all, key = { _, song -> song.id }, span = { _, _ -> wholeLine() }) { i, song -> SongRow(state, song, art = true) { state.listen(all, i) } }
        }
    }
}

/** A video: its frame, its length in the corner, its name. */
@Composable
private fun VideoTile(v: PhoneVideo, onClick: () -> Unit) {
    Column(Modifier.iosClick(onClick)) {
        Box {
            AsyncImage(PhonePicture(v.uri), null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Palette.surface), contentScale = ContentScale.Crop)
            Text(clock(v.durationMs / 1000.0), style = IosType.caption, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(v.name.substringBeforeLast('.'), style = IosType.footnote, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** An album, by the first of its songs. */
@Composable
private fun AlbumTile(first: Item, hold: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.iosHold(hold, onClick)) {
        AlbumArt(PhonePicture(first.id), Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Text(first.album.orEmpty(), style = IosType.footnote, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(first.artistLine, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Line(title: String, sub: String, hold: (() -> Unit)?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().then(if (hold != null) Modifier.iosHold(hold, onClick) else Modifier.iosClick(onClick))) {
        Column(Modifier.padding(vertical = 9.dp)) {
            Text(title, style = IosType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(thickness = 0.5.dp, color = Palette.border)
    }
}

/** An album's or an artist's songs. */
@Composable
private fun SongList(state: AppState, title: String, songs: List<Item>, onBack: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().pageGround(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth()) { IosCircle(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, size = 34) }
                AlbumArt(songs.firstOrNull()?.let { PhonePicture(it.id) }, Modifier.width(220.dp), 10.dp, open = true)
                Text(title, style = IosType.title, color = Palette.textPrimary, textAlign = TextAlign.Center)
                IosCaption(counted(songs.size, "song"))
                PlayAndShuffle({ state.listen(songs) }, { state.listen(songs.shuffled()) })
            }
        }
        itemsIndexed(songs, key = { _, song -> song.id }) { i, song -> SongRow(state, song, art = true) { state.listen(songs, i) } }
    }
}
