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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.clock
import app.lumiere.android.tv.TvChooser
import app.lumiere.android.ui.Follow
import app.lumiere.android.ui.Foot
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.Marks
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
import app.lumiere.android.ui.focusLine
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.rememberTvScroll

/**
 * A music library on a TV, in Home's pattern: the tabs in a band that never moves, and once the covers are reached the
 * chosen one told about over that band. Back goes up to the tabs first, from however far down.
 */
@Composable
fun MusicScreen(state: AppState, view: Item) {
    if (!LocalFormFactor.current.isTv) { PhoneMusicScreen(state, view); return }
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val shelves = kept("shelves") { MusicShelves(server, userId, view.id) }
    var tab by kept("tab") { mutableStateOf(MusicTab.Listen) }
    var searching by kept("searching") { mutableStateOf(false) }
    /** The card the remote is on, told about over the band. */
    var told by remember { mutableStateOf<Item?>(null) }
    /** A choice open over the page. */
    var choosing by remember { mutableStateOf<Choosing?>(null) }
    val tabs = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().pageGround().leftOpensMenu(state)) {
        val band = maxHeight * TvSpace.strip
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(band).padding(start = TvSpace.margin, end = TvSpace.margin, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                Text(view.name, style = TvType.title, modifier = Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(50)).background(Palette.surface).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    // A tab changes when pressed, not as the remote passes over it.
                    MusicTab.entries.forEach { t ->
                        val lit = !searching && tab == t
                        TvPill({ tab = t; searching = false; told = null }, if (lit) Modifier.focusRequester(tabs) else Modifier, selected = lit) { Text(t.name) }
                    }
                    TvPill({ searching = true; told = null }, if (searching) Modifier.focusRequester(tabs) else Modifier, selected = searching) {
                        Mark(Marks.lens, size = 16.dp)
                        Text("Search", Modifier.padding(start = 6.dp))
                    }
                }
            }
            if (searching) TvMusicSearch(state, server, view.id)
            else when (tab) {
                MusicTab.Listen -> TvListen(state, server, view.id, tabs)
                MusicTab.Songs -> Songs(state, server, shelves, tabs) { choosing = it }
                // Each its own Top 10 across the head, as on the Mac.
                MusicTab.Albums -> Albums(state, server, shelves, view.id, tabs, { choosing = it }) { told = it }
                MusicTab.Artists -> Covers(shelves.artists, tabs, onTold = { told = it?.item }, letter = { letterOf(it.item.name, artist = true) },
                    jump = { to -> fromLetter(shelves.artists.rows.map { it.item.name }, to) },
                    head = { onHere -> TopOf(state, server, view.id, artists = true, onHere) }) { g ->
                    ArtistCard(g, server) { state.push(Screen.Artist(g.item, view.id, g.ids, g.imageId, g.imageTag)) }
                }
                // Genres are 16:9 cards, so four across.
                MusicTab.Genres -> Covers(shelves.genres, tabs, across = 4, onTold = { told = it }, letter = { letterOf(it.name) },
                    jump = { to -> fromLetter(shelves.genres.rows.map { it.name }, to) }) {
                    GenreCard(it, server) { state.push(Screen.MusicGenre(it.name, view.id)) }
                }
                MusicTab.Playlists -> Covers(shelves.playlists, tabs, onTold = { told = it }) { SquareCard(it, server) { state.push(Screen.Playlist(it.id, it.name)) } }
            }
        }
        StripOverlay(told, server, Modifier.fillMaxWidth().height(band))
        choosing?.let { c -> TvChooser(c.title, c.options, c.now, c.none, onPick = c.pick, onClose = { choosing = null }) }
    }
}

/** The albums, in the order and of the kind chosen. Its Top 10 is of them all, so it goes while they are narrowed. */
@Composable
private fun Albums(state: AppState, server: Server, shelves: MusicShelves, library: String, tabs: FocusRequester, ask: (Choosing) -> Unit, onTold: (Item?) -> Unit) {
    var order by kept("albums' order") { mutableStateOf(AlbumOrder.Title) }
    var choice by kept("albums chosen") { mutableStateOf(MusicChoice()) }
    val byTitle = order == AlbumOrder.Title
    Covers(shelves.albums(order, choice), tabs, onTold = onTold, none = "No albums with these choices.".takeUnless { choice.plain },
        letter = if (byTitle) { album -> letterOf(album.name) } else null, jump = { shelves.albumsFrom(it, choice) },
        head = { onHere ->
            Column {
                Choices(shelves, choice, songs = false, ask, Modifier.onFocusChanged { if (it.hasFocus) onHere() }, { choice = it }) {
                    Choice(order.label, !byTitle) { ask(Choosing("Sort by", AlbumOrder.entries.map { it.label }, order.label, none = null) { to -> order = AlbumOrder.entries.first { it.label == to } }) }
                }
                if (choice.plain && byTitle) TopOf(state, server, library, artists = false, onHere)
            }
        }) { SquareCard(it, server) { state.push(Screen.Album(it.id)) } }
}

/**
 * One tab's cards. [onTold] is given the card the remote is on once the first line has gone by, and nothing before. Where a
 * card has a [letter] the letters stand at the right, and [jump] says where one begins.
 */
@Composable
private fun <T> Covers(pages: Pages<T>, tabs: FocusRequester, across: Int = 6, onTold: (T?) -> Unit, none: String? = null, letter: ((T) -> String)? = null,
                       jump: suspend (String) -> Int? = { null }, head: (@Composable (onHere: () -> Unit) -> Unit)? = null, card: @Composable (T) -> Unit) = SteeredPage {
    val grid: LazyGridState = rememberLazyGridState()
    var at by remember { mutableStateOf<Int?>(null) }
    val heads = if (head != null) 1 else 0
    val landing = remember { Landing() }
    ReadOn(pages, grid)
    SteeredGrid(grid, at, landing = LINE)
    BackToTop(tabs, { grid.firstVisibleItemIndex > 0 }) { grid.scrollToItem(0) }
    val under by remember(grid, across) { derivedStateOf { grid.firstVisibleItemIndex >= across } }
    LaunchedEffect(at, pages.rows, under) {
        onTold(at?.takeIf { under }?.let { pages.rows.getOrNull(it - heads) })
    }
    Row(Modifier.fillMaxSize()) {
        val rail = letter != null && pages.rows.size >= LONG
        // The rows in its head go out to the page's edge, which here is the letters'.
        LazyVerticalGrid(GridCells.Fixed(across), Modifier.weight(1f).fillMaxHeight().then(if (rail) Modifier.clipToBounds() else Modifier).onFocusChanged { if (!it.hasFocus) at = null }, state = grid,
            contentPadding = PaddingValues(start = TvSpace.margin, end = if (rail) TvSpace.margin - RAIL else TvSpace.margin, top = 12.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap), verticalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
            head?.let { item(key = "head", span = { GridItemSpan(maxLineSpan) }) { it { at = 0 } } }
            itemsIndexed(pages.rows, key = { _, row -> pages.id(row) }) { i, row ->
                Box(Modifier.onFocusChanged { if (it.hasFocus) at = i + heads }.then(landing.on(i))) { card(row) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Foot(pages, none ?: "Nothing here yet.") }
        }
        if (rail && letter != null) LetterRail({ pages.rows.getOrNull(grid.firstVisibleItemIndex - heads)?.let(letter) }, landing) { to ->
            jump(to)?.also { grid.scrollToItem(it + heads, -(grid.layoutInfo.viewportSize.height * LINE).toInt()) }
        }
    }
}

/** The songs, in the order and of the kind chosen. A long list moves only as far as it has to. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Songs(state: AppState, server: Server, shelves: MusicShelves, tabs: FocusRequester, ask: (Choosing) -> Unit) {
    var order by kept("order") { mutableStateOf(TrackOrder.Title) }
    var choice by kept("songs chosen") { mutableStateOf(MusicChoice()) }
    val pages = shelves.songs(order, choice)
    val list = rememberLazyListState()
    val landing = remember { Landing() }
    ReadOn(pages, list)
    BackToTop(tabs, { list.firstVisibleItemIndex > 0 }) { list.scrollToItem(0) }
    Row(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), list, contentPadding = PaddingValues(bottom = 96.dp)) {
                item("choices") {
                    Choices(shelves, choice, songs = true, ask, Modifier, { choice = it }) {
                        Choice(order.label, order != TrackOrder.Title) { ask(Choosing("Sort by", TrackOrder.entries.map { it.label }, order.label, none = null) { to -> order = TrackOrder.entries.first { it.label == to } }) }
                        Choice("Shuffle") { state.act { state.listen(shelves.toPlay(null, choice)) } }
                    }
                }
                itemsIndexed(pages.rows, key = { _, song -> song.id }) { i, song ->
                    Box(landing.on(i)) { TrackRow(song, server, showArt = true) { state.listen(pages.rows, i) } }
                }
                item { Box(Modifier.padding(horizontal = TvSpace.margin)) { Foot(pages, if (choice.plain) "Nothing here yet." else "No songs with these choices.") } }
            }
        }
        if (order == TrackOrder.Title && pages.rows.size >= LONG)
            LetterRail({ pages.rows.getOrNull(list.firstVisibleItemIndex - 1)?.let { letterOf(it.name) } }, landing) { to ->
                // One line down, where the list would bring it anyway: it shows what comes before as well.
                shelves.songsFrom(to, choice)?.also { list.scrollToItem(it + 1, -(list.layoutInfo.visibleItemsInfo.lastOrNull { row -> row.key != "choices" }?.size ?: 0)) }
            }
    }
}

/** Where a chosen line of covers stands, of the grid's height. */
private const val LINE = 0.02f

/** From how many on a list is worth jumping along. */
private const val LONG = 40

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

/** A song on a TV, by its cover or, on its own album's page, its number. [margin]: from the sides of what it stands in to its words. */
@Composable
fun TrackRow(song: Item, server: Server, showArt: Boolean, place: Int? = null, margin: Dp = LocalFormFactor.current.gutter, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = margin - 12.dp).focusLine(onClick).padding(horizontal = 12.dp, vertical = 8.dp),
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
