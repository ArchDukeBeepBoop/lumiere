package app.lumiere.android.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.clock
import app.lumiere.android.ui.Follow
import app.lumiere.android.ui.Foot
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Pages
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.ReadOn
import app.lumiere.android.ui.SteeredGrid
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.StripOverlay
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.rememberTvScroll

/**
 * A music library on a TV, in Home's pattern: the tabs in a band that never moves, and once the covers are reached the
 * chosen one told about over that band.
 */
@Composable
fun MusicScreen(state: AppState, view: Item) {
    if (!LocalFormFactor.current.isTv) { PhoneMusicScreen(state, view); return }
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val shelves = kept("shelves") { MusicShelves(server, userId, view.id) }
    var tab by kept("tab") { mutableStateOf(MusicTab.Listen) }
    /** The card the remote is on, told about over the band. */
    var told by remember { mutableStateOf<Item?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize().pageGround()) {
        val band = maxHeight * TvSpace.strip
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(band).padding(start = TvSpace.margin, end = TvSpace.margin, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                Text(view.name, style = TvType.title, modifier = Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(50)).background(Palette.surface.copy(alpha = 0.72f)).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    // A tab changes when pressed, not as the remote passes over it.
                    MusicTab.entries.forEach { t -> TvPill({ tab = t; told = null }, selected = tab == t) { Text(t.name) } }
                }
            }
            if (tab == MusicTab.Listen) TvListen(state, server, view.id)
            else if (tab == MusicTab.Songs) Songs(state, server, shelves)
            else SteeredPage {
                when (tab) {
                    // Each its own Top 10 across the head, as on the Mac.
                    MusicTab.Albums -> Covers(shelves.albums, onTold = { told = it }, head = { onHere -> TopOf(state, server, view.id, artists = false, onHere) }) {
                        SquareCard(it, server) { state.push(Screen.Album(it.id)) }
                    }
                    MusicTab.Artists -> Covers(shelves.artists, onTold = { told = it?.item }, head = { onHere -> TopOf(state, server, view.id, artists = true, onHere) }) { g ->
                        ArtistCard(g, server) { state.push(Screen.Artist(g.item, view.id, g.ids, g.imageId, g.imageTag)) }
                    }
                    // Genres are 16:9 cards, so four across.
                    MusicTab.Genres -> Covers(shelves.genres, across = 4, onTold = { told = it }) {
                        GenreCard(it, server) { state.push(Screen.MusicGenre(it.name, view.id)) }
                    }
                    else -> Covers(shelves.playlists, onTold = { told = it }) { SquareCard(it, server) { state.push(Screen.Playlist(it.id, it.name)) } }
                }
            }
        }
        StripOverlay(told, server, Modifier.fillMaxWidth().height(band))
    }
}

/** One tab's cards. [onTold] is given the card the remote is on once the first line has gone by, and nothing before. */
@Composable
private fun <T> Covers(pages: Pages<T>, across: Int = 6, onTold: (T?) -> Unit, head: (@Composable (onHere: () -> Unit) -> Unit)? = null,
                       card: @Composable (T) -> Unit) {
    val grid: LazyGridState = rememberLazyGridState()
    var at by remember { mutableStateOf<Int?>(null) }
    val heads = if (head != null) 1 else 0
    ReadOn(pages, grid)
    SteeredGrid(grid, at, landing = 0.02f)
    val under by remember(grid, across) { derivedStateOf { grid.firstVisibleItemIndex >= across } }
    LaunchedEffect(at, pages.rows, under) {
        onTold(at?.takeIf { under }?.let { pages.rows.getOrNull(it - heads) })
    }
    LazyVerticalGrid(GridCells.Fixed(across), Modifier.fillMaxSize().onFocusChanged { if (!it.hasFocus) at = null }, state = grid,
        contentPadding = PaddingValues(start = TvSpace.margin, end = TvSpace.margin, top = 12.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap), verticalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
        head?.let { item(key = "head", span = { GridItemSpan(maxLineSpan) }) { it { at = 0 } } }
        itemsIndexed(pages.rows, key = { _, row -> pages.id(row) }) { i, row ->
            Box(Modifier.onFocusChanged { if (it.hasFocus) at = i + heads }) { card(row) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Foot(pages) }
    }
}

/** The songs, in the order chosen. A long list moves only as far as it has to. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Songs(state: AppState, server: Server, shelves: MusicShelves) {
    var order by kept("order") { mutableStateOf(TrackOrder.Title) }
    val pages = shelves.songs(order)
    val list = rememberLazyListState()
    ReadOn(pages, list)
    LazyRow(contentPadding = PaddingValues(horizontal = TvSpace.margin, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TrackOrder.entries) { o -> TvPill({ order = o }, selected = order == o) { Text(o.label) } }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
            itemsIndexed(pages.rows, key = { _, song -> song.id }) { i, song ->
                TrackRow(song, server, showArt = true) { state.listen(pages.rows, i) }
            }
            item { Box(Modifier.padding(horizontal = TvSpace.margin)) { Foot(pages) } }
        }
    }
}

/** An artist: their photo, or a member's, or an album's cover, over their initials. */
@Composable
fun ArtistCard(g: ArtistGroup, server: Server, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Portrait(g.item.name, g.imageId?.let { server.imageUrl(it, "Primary", g.imageTag, 400) }, Modifier.fillMaxWidth().aspectRatio(1f).focusCard({}, onClick, CircleShape, null))
        Spacer(Modifier.height(14.dp))
        Text(g.item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** An album or a playlist. */
@Composable
fun SquareCard(item: Item, server: Server, onClick: () -> Unit) {
    Column {
        AlbumArt(server.imageUrl(item.id, "Primary", item.primaryTag, 400), Modifier.fillMaxWidth().focusCard(onClick), name = item.name)
        // Clear of the picture once it has grown.
        Spacer(Modifier.height(14.dp))
        Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        (item.albumArtist ?: item.year?.toString())?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A song on a TV, by its cover or, on its own album's page, its number. */
@Composable
fun TrackRow(song: Item, server: Server, showArt: Boolean, place: Int? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().focusCard(onClick).padding(horizontal = LocalFormFactor.current.gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        place?.let { Text("$it", Modifier.width(30.dp), style = TvType.title, color = Palette.textMuted) }
        if (showArt) AlbumArt(cover(song, server, 120), Modifier.size(44.dp), 4.dp)
        else Text(song.indexNumber?.toString().orEmpty(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(song.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (Music.current?.id == song.id) Palette.accent else Palette.textPrimary)
            Text(listOfNotNull(song.artistLine.ifEmpty { null }, song.album.takeIf { showArt }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        song.runtimeTicks?.let { Text(clock(it / TICKS_PER_SECOND.toDouble()), style = MaterialTheme.typography.labelMedium) }
    }
}
