package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.collections
import app.lumiere.android.api.favourites
import app.lumiere.android.api.playlistItems
import app.lumiere.android.api.playlists
import app.lumiere.android.api.worksOf
import app.lumiere.android.music.listen
import app.lumiere.android.open

/** Inside the TV's Library page, whose own band names the page and leads to the others. */
val LocalInTvLibrary = staticCompositionLocalOf { false }

/** A list short enough to be read at once. */
private const val WHOLE = 5_000

/**
 * A titled grid of cards, read [page] at a time. [asked]: what is chosen on the page and changes the answer. [header], over
 * the cards, is given those read so far; it stays while another choice loads, so that the remote does.
 */
@Composable
fun GridScreen(state: AppState, title: String, empty: String, shape: CardShape = CardShape.Poster, asked: Any? = null, page: Int = 60,
               keep: (Item) -> Boolean = { true }, header: (@Composable (List<Item>) -> Unit)? = null,
               load: suspend (start: Int, count: Int) -> List<Item>) {
    val server = state.server ?: return
    val form = LocalFormFactor.current
    val tv = form.isTv
    val inLibrary = LocalInTvLibrary.current
    val pages = kept("$title $asked ${state.privateLibraries}") { Pages(page, Item::id, keep = { keep(it) && !state.hides(it.libraryId) }, load = load) }
    val head = header.takeUnless { inLibrary }
    val across = when {
        tv -> if (shape == CardShape.Wide) 4 else 6
        shape == CardShape.Wide -> (phoneColumns() - 1).coerceAtLeast(2)
        else -> phoneColumns()
    }
    val grid = key(asked) { rememberLazyGridState() }
    var at by remember { mutableStateOf<Int?>(null) }
    ReadOn(pages, grid)
    if (tv) SteeredGrid(grid, at, landing = 0.02f)

    Column(Modifier.fillMaxSize().background(Palette.ground)) {
        if (!tv) IosLargeTitle(title)
        else if (!inLibrary) Text(title, style = TvType.title, modifier = Modifier.padding(start = TvSpace.margin, top = 28.dp, bottom = 14.dp))
        val side = if (tv) TvSpace.margin else form.gutter
        val cards = @Composable {
            LazyVerticalGrid(GridCells.Fixed(across), Modifier.fillMaxSize(), grid,
                contentPadding = PaddingValues(start = side, end = side, top = if (tv) 12.dp else 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) TvSpace.cardGap else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (tv) TvSpace.cardGap else 18.dp)) {
                if (head != null) line("header") { Box(Modifier.onFocusChanged { if (it.hasFocus) at = 0 }) { head(pages.rows) } }
                if (pages.waiting) line("waiting") { SkeletonLine(across, shape.ratio) }
                itemsIndexed(pages.rows, key = { _, item -> item.id }) { i, item ->
                    Box(Modifier.onFocusChanged { if (it.hasFocus) at = i + if (head != null) 1 else 0 }) {
                        ItemCard(item, server, shape, fill = true) { state.open(item) }
                    }
                }
                line { Foot(pages, empty) }
            }
        }
        if (tv) SteeredPage(cards) else cards()
    }
}

@Composable
fun FavouritesScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    GridScreen(state, "Favourites", "Nothing starred yet. Choose Favourite on a title or an album.", header = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LChip(false, { state.push(Screen.Collections) }, { Text("Collections") })
            LChip(false, { state.push(Screen.Playlists) }, { Text("Playlists") })
        }
    }) { start, count -> server.favourites(userId, start, count) }
}

/** The Mac's collections. One of a single title is left out: it says no more than the title. */
@Composable
fun CollectionsScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    GridScreen(state, "Collections", "No collections yet.", keep = { (it.childCount ?: 2) > 1 }) { start, count ->
        server.collections(userId, start, count)
    }
}

@Composable
fun PlaylistsScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    GridScreen(state, "Playlists", "No playlists yet. Make them in Lumiere on the Mac.",
        shape = if (LocalFormFactor.current.isTv) CardShape.Wide else CardShape.Poster, page = WHOLE) { _, _ -> server.playlists(userId) }
}

/** A playlist: its titles, with Play and Shuffle for its songs. */
@Composable
fun PlaylistScreen(state: AppState, id: String, name: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    GridScreen(state, name, "This playlist is empty.", page = WHOLE, header = { titles ->
        val songs = titles.filter { it.isAudio }
        if (songs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LButton(onClick = { state.listen(songs) }) { Text("Play") }
            LButton(primary = false, onClick = { state.listen(songs.shuffled()) }) { Text("Shuffle") }
        }
    }) { _, _ -> server.playlistItems(userId, id) }
}

/** Everything a person is in, on a phone. The TV has a page for people: TvPersonScreen. */
@Composable
fun PersonScreen(state: AppState, id: String, name: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    GridScreen(state, name, "Nothing here with $name.") { start, count -> server.worksOf(userId, id, start, count) }
}
