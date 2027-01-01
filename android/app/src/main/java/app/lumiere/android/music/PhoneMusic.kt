package app.lumiere.android.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.clock
import app.lumiere.android.ui.Foot
import app.lumiere.android.ui.IosChip
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosSegmented
import app.lumiere.android.ui.IosTintedButton
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Pages
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.ReadOn
import app.lumiere.android.ui.iosHold
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.line
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.phoneColumns
import app.lumiere.android.ui.wholeLine

/** A music library on a phone: its title, then its front page or one of its five lists. */
@Composable
fun PhoneMusicScreen(state: AppState, view: Item) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val shelves = kept("shelves") { MusicShelves(server, userId, view.id) }
    var tab by kept("tab") { mutableStateOf(MusicTab.Listen) }
    var order by kept("order") { mutableStateOf(TrackOrder.Title) }
    val pages: Pages<*>? = when (tab) {
        MusicTab.Listen -> null
        MusicTab.Albums -> shelves.albums()
        MusicTab.Artists -> shelves.artists
        MusicTab.Genres -> shelves.genres
        MusicTab.Songs -> shelves.songs(order)
        MusicTab.Playlists -> shelves.playlists
    }
    val grid = rememberLazyGridState()
    if (pages != null) ReadOn(pages, grid)
    val listed = tab == MusicTab.Artists || tab == MusicTab.Songs
    LazyVerticalGrid(GridCells.Fixed(coversAcross()), Modifier.fillMaxSize().pageGround(), state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(if (listed) 0.dp else 18.dp)) {
        line { IosLargeTitle(view.name, 0.dp) }
        line { IosSegmented(MusicTab.entries.map { it.name }, tab.ordinal, { tab = MusicTab.entries[it] }, Modifier.padding(vertical = 6.dp)) }
        when (tab) {
            MusicTab.Listen -> line { PhoneListen(state, server, view.id) }
            MusicTab.Albums -> {
                line { TopOf(state, server, view.id, artists = false) }
                items(shelves.albums().rows, key = { it.id }) { AlbumCard(state, it, server, it.albumArtist) { state.push(Screen.Album(it.id)) } }
            }
            MusicTab.Artists -> {
                line { TopOf(state, server, view.id, artists = true) }
                items(shelves.artists.rows, key = { it.item.id }, span = { wholeLine() }) { g ->
                    ArtistRow(g, server, { state.hold(g.item, HeldFrom(view.id, g.ids, picture = g.imageId?.let { server.imageUrl(it, "Primary", g.imageTag, 500) })) }) { state.push(Screen.Artist(g.item, view.id, g.ids, g.imageId, g.imageTag)) }
                }
            }
            MusicTab.Genres -> items(shelves.genres.rows, key = { it.id }) {
                PhoneGenreCard(it, server, { state.hold(it, HeldFrom(view.id)) }) { state.push(Screen.MusicGenre(it.name, view.id)) }
            }
            MusicTab.Songs -> {
                val songs = shelves.songs(order).rows
                line {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        PlayAndShuffle(play = { state.act { state.listen(shelves.toPlay(order)) } },
                            shuffle = { state.act { state.listen(shelves.toPlay(null)) } })
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(TrackOrder.entries) { o -> IosChip(order == o, o.label) { order = o } }
                        }
                    }
                }
                itemsIndexed(songs, key = { _, song -> song.id }, span = { _, _ -> wholeLine() }) { i, song ->
                    SongRow(state, song, art = true) { state.listen(songs.toList(), i) }
                }
            }
            MusicTab.Playlists -> items(state.visible(shelves.playlists.rows), key = { it.id }) {
                AlbumCard(state, it, server, null) { state.push(Screen.Playlist(it.id, it.name)) }
            }
        }
        if (pages != null) line { Foot(pages) }
    }
}

/** Two covers across a phone held upright, and more in a wider window. */
@Composable
internal fun coversAcross(): Int = (phoneColumns() - 1).coerceAtLeast(2)

@Composable
fun PlayAndShuffle(play: () -> Unit, shuffle: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IosTintedButton("Play", Icons.Default.PlayArrow, play, Modifier.weight(1f))
        IosTintedButton("Shuffle", Icons.Default.Shuffle, shuffle, Modifier.weight(1f))
    }
}

/** An album or a playlist: its cover, its name, and who it is [by], or else its year. */
@Composable
internal fun AlbumCard(state: AppState, item: Item, server: Server, by: String?, onClick: () -> Unit) {
    Column(Modifier.iosHold({ state.hold(item) }, onClick)) {
        AlbumArt(server.imageUrl(item.id, "Primary", item.primaryTag, 500), Modifier.fillMaxWidth(), name = item.name)
        Spacer(Modifier.height(6.dp))
        Text(item.name, style = IosType.footnote.copy(fontWeight = FontWeight.Medium), color = Palette.textPrimary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        (by ?: item.year?.toString())?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun ArtistRow(g: ArtistGroup, server: Server, hold: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().iosHold(hold, onClick)) {
        Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(g.item.name, g.imageId?.let { server.imageUrl(it, "Primary", g.imageTag, 160) }, Modifier.size(50.dp), IosType.headline)
            Spacer(Modifier.width(12.dp))
            Text(g.item.name, style = IosType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Palette.textMuted)
        }
        HorizontalDivider(Modifier.padding(start = 62.dp), thickness = 0.5.dp, color = Palette.border)
    }
}

/** A song by its cover, or by its number on its own album's page. Its name is lit while it is on, and held, it opens its menu. [end] stands in place of its length. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(state: AppState, song: Item, art: Boolean, end: (@Composable RowScope.() -> Unit)? = null, from: HeldFrom = HeldFrom(), onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClickLabel = "Options", onLongClick = { state.hold(song, from) }, onClick = onClick)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (art) {
                AlbumArt(cover(song, state.server, 120), Modifier.size(46.dp), 5.dp)
                Spacer(Modifier.width(12.dp))
            } else Text(song.indexNumber?.toString().orEmpty(), style = IosType.body, color = Palette.textMuted, modifier = Modifier.width(28.dp))
            Column(Modifier.weight(1f)) {
                Text(song.name, style = IosType.body, color = if (Music.current?.id == song.id) Palette.accent else Palette.textPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                // On the album's own page only a guest needs naming.
                val by = song.artistLine.takeIf { it.isNotEmpty() && (art || it != song.albumArtist) }
                val under = listOfNotNull(by, song.album.takeIf { art }).joinToString(" · ")
                if (under.isNotEmpty()) Text(under, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (end != null) end()
            else song.runtimeTicks?.let { Text(clock(it / TICKS_PER_SECOND.toDouble()), style = IosType.footnote, color = Palette.textMuted) }
        }
        HorizontalDivider(Modifier.padding(start = if (art) 58.dp else 28.dp), thickness = 0.5.dp, color = Palette.border)
    }
}
