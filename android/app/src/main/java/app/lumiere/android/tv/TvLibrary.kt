package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor as LocalTvContentColor
import androidx.tv.material3.Surface
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.genres
import app.lumiere.android.downloads.DownloadsScreen
import app.lumiere.android.ui.CollectionsScreen
import app.lumiere.android.ui.FavouritesScreen
import app.lumiere.android.ui.LibraryShelf
import app.lumiere.android.ui.LocalInTvLibrary
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.PlaylistsScreen
import app.lumiere.android.ui.StripOverlay
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.hoverFocuses
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.leftSideways
import app.lumiere.android.ui.shelfOf
import app.lumiere.android.ui.shuffle
import app.lumiere.android.videoLibraries
import kotlinx.coroutines.delay

/** What the Library page can be on, [key] telling one from another whatever joins or leaves the list. */
private sealed class Shelf(val key: String, val name: String, val icon: ImageVector) {
    class Library(val view: Item) : Shelf(view.id, view.name, when {
        view.collectionType == "movies" -> Icons.Default.Movie
        view.collectionType == "tvshows" -> Icons.Default.Tv
        view.name.contains("3D", ignoreCase = true) -> Icons.Default.ViewInAr
        view.collectionType.isNullOrEmpty() -> Icons.Default.Folder
        else -> Icons.Default.VideoLibrary
    }) {
        /** One of no kind, such as 3D or My Videos, is folders on disk, and is browsed as folders. */
        val inFolders: Boolean get() = view.collectionType.isNullOrEmpty()
    }
    data object Favourites : Shelf("favourites", "Favourites", Icons.Default.Star)
    data object Collections : Shelf("collections", "Collections", Icons.Default.VideoLibrary)
    data object Playlists : Shelf("playlists", "Playlists", Icons.AutoMirrored.Filled.PlaylistPlay)
    data object Downloads : Shelf("downloads", "Downloaded", Icons.Default.Download)
}

private enum class Choosing { Order, Genre, Letter }

/**
 * The Library page: which library, in a slim capsule at the left that opens when the remote reaches it; its name, order and
 * filters in a band across the top that never moves; its posters below. [first]: the library to open on.
 */
@Composable
fun TvLibraryScreen(state: AppState, first: String? = null) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val shelves by remember(state) { derivedStateOf {
        state.videoLibraries.map { Shelf.Library(it) } + listOf(Shelf.Favourites, Shelf.Collections, Shelf.Playlists, Shelf.Downloads)
    } }
    var at by kept("at") { mutableStateOf(first) }
    val current = shelves.firstOrNull { it.key == at } ?: shelves.first()
    var strip by remember(current.key) { mutableStateOf<Item?>(null) }
    val library = (current as? Shelf.Library)?.takeIf { !it.inFolders }?.view
    val shelf = library?.let { key(it.id) { shelfOf(state, server, userId, it.id) } }
    val page = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.ground)) {
        val band = maxHeight * TvSpace.strip
        var choosing by remember(current.key) { mutableStateOf<Choosing?>(null) }
        val genres = library?.let { key(it.id) { answer("genres ${it.id}") { server.genres(userId, it.id) }.value } }.orEmpty()
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(band).padding(start = TvSpace.margin, end = TvSpace.margin, bottom = 12.dp),
                verticalAlignment = Alignment.Bottom) {
                Text(current.name, style = TvType.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (library != null && shelf != null) Filters(shelf, genres.isNotEmpty(), { choosing = it }) { state.shuffle(library) }
            }
            Box(Modifier.fillMaxSize().focusRequester(page).focusGroup()) {
                CompositionLocalProvider(LocalInTvLibrary provides true) {
                    when (current) {
                        is Shelf.Library -> key(current.key) {
                            if (shelf == null) TvFolderBrowser(state, current.view) else TvLibraryGrid(state, current.view, shelf) { strip = it }
                        }
                        Shelf.Favourites -> FavouritesScreen(state)
                        Shelf.Collections -> CollectionsScreen(state)
                        Shelf.Playlists -> PlaylistsScreen(state)
                        Shelf.Downloads -> DownloadsScreen(state)
                    }
                }
            }
        }
        // Deep in the grid the band tells of the chosen title instead. It covers the band, never the posters.
        StripOverlay(strip, server, Modifier.fillMaxWidth().height(band))
        LibrarySwitcher(state, shelves, current.key, page, Modifier.align(Alignment.CenterStart)) { at = it }
        if (shelf != null) choosing?.let { Chooser(it, shelf, genres) { choosing = null } }
    }
}

@Composable
private fun Filters(shelf: LibraryShelf, hasGenres: Boolean, choose: (Choosing) -> Unit, shuffle: () -> Unit) {
    val q = shelf.query
    @Composable fun Pill(label: String, on: Boolean = false, onClick: () -> Unit) =
        TvPill(onClick, selected = on) { Text(label, style = MaterialTheme.typography.titleSmall) }
    Row(Modifier.clip(RoundedCornerShape(50)).background(Palette.surface.copy(alpha = 0.72f)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        TvPill({ choose(Choosing.Order) }) {
            Mark(Symbols.sort, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(q.sorted.label, style = MaterialTheme.typography.titleSmall)
        }
        Pill("Unwatched", q.unwatched) { shelf.ask(q.copy(unwatched = !q.unwatched)) }
        Pill("Favourites", q.starred) { shelf.ask(q.copy(starred = !q.starred)) }
        if (hasGenres) Pill(q.genre ?: "Genre", q.genre != null) { choose(Choosing.Genre) }
        Pill(q.from?.let { "From $it" } ?: "Letter", q.from != null) { choose(Choosing.Letter) }
        Pill("Shuffle", onClick = shuffle)
    }
}

@Composable
private fun Chooser(choosing: Choosing, shelf: LibraryShelf, genres: List<String>, close: () -> Unit) {
    val q = shelf.query
    when (choosing) {
        Choosing.Order -> TvChooser("Sort", LibraryOrder.entries.map { it.label }, q.sorted.label, allLabel = null,
            onPick = { label -> shelf.ask(q.copy(order = LibraryOrder.entries.first { it.label == label }, from = null)) }, onClose = close)
        Choosing.Genre -> TvChooser("Genre", genres, q.genre, onPick = { shelf.ask(q.copy(genre = it)) }, onClose = close)
        Choosing.Letter -> TvChooser("Starting From", ('A'..'Z').map { it.toString() }, q.from, onPick = { shelf.ask(q.copy(from = it)) }, onClose = close)
    }
}

/**
 * The libraries: closed, a slim pill at the left edge showing where you are; reached with Left, it opens into the list.
 * OK chooses, and Left once more opens the main menu. Right or Back puts it away and asks for the card the remote came
 * from: the list lies over the cards beside it, where a move to the right finds nothing.
 */
@Composable
private fun LibrarySwitcher(state: AppState, shelves: List<Shelf>, at: String, page: FocusRequester, modifier: Modifier, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Opening swaps the closed circle for the list, and focus is briefly nowhere: only once the list holds the remote does
    // losing it close the capsule.
    var settled by remember { mutableStateOf(false) }
    val here = remember { FocusRequester() }
    var from by remember { mutableStateOf<FocusRequester?>(null) }
    fun putAway() {
        if (from?.let { runCatching { it.requestFocus() }.isSuccess } != true) runCatching { page.requestFocus() }
    }
    if (open) BackHandler { putAway() }
    // What was chosen takes the remote as soon as its page has something to hold it, unless a key is pressed first.
    var chose by remember { mutableStateOf(false) }
    LaunchedEffect(chose) {
        repeat(50) { delay(100); if (chose && open) putAway() }
        chose = false
    }
    LaunchedEffect(open) {
        settled = false
        if (open) { delay(30); runCatching { here.requestFocus() }; settled = true }
    }
    Column(modifier.padding(start = 2.dp)
        .onFocusChanged {
            if (it.hasFocus && !open) { from = OnPage.card; open = true } else if (!it.hasFocus && settled) open = false
        }
        .leftSideways()
        .onPreviewKeyEvent { e ->
            if (e.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            chose = false
            when (e.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (Flavor.quest) false else { state.tvMenuOpen = true; true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { putAway(); true }
                else -> false
            }
        }
        .animateContentSize()
        .clip(RoundedCornerShape(28.dp))
        .background(Palette.surface)
        .then(if (open) Modifier.width(220.dp).padding(10.dp) else Modifier.padding(1.5.dp)),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val others = shelves.indexOfFirst { it !is Shelf.Library }
        if (!open) shelves.firstOrNull { it.key == at }?.let { ClosedSwitcher(it, Modifier.focusRequester(here)) }
        else shelves.forEachIndexed { i, s -> key(s.key) {
            if (i == others) Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
            val chosen = s.key == at
            TvPill({ if (!chosen) from = null; onChoose(s.key); chose = true },
                (if (chosen) Modifier.focusRequester(here) else Modifier).fillMaxWidth(),
                selected = chosen, tint = if (chosen) Palette.textPrimary else Palette.textSecondary) {
                Icon(s.icon, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        } }
    }
}

/** The library's symbol alone, clear of the band beside it even while that is lifted. */
@Composable
private fun ClosedSwitcher(shelf: Shelf, modifier: Modifier) {
    Surface({ }, modifier.size(34.dp).hoverFocuses(), shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.textPrimary,
            focusedContainerColor = Palette.textPrimary, focusedContentColor = Palette.canvas)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(shelf.icon, shelf.name, Modifier.size(18.dp), LocalTvContentColor.current) }
    }
}
