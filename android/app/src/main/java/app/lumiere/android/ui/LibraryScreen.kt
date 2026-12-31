package app.lumiere.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Facet
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.Seen
import app.lumiere.android.api.Server
import app.lumiere.android.api.genres
import kotlinx.coroutines.delay

/** A library on the phone: its name with Shuffle beside it, a search field, the filters, and three posters across. The TV's is TvLibraryScreen. */
@Composable
fun LibraryScreen(state: AppState, view: Item) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val shelf = shelfOf(state, server, userId, view.id)
    val genres = answer("genres") { server.genres(userId, view.id) }.value.orEmpty()
    var typed by rememberSaveable { mutableStateOf(shelf.query.named) }
    LaunchedEffect(typed) {
        if (typed.trim() == shelf.query.named) return@LaunchedEffect
        delay(350)
        shelf.ask(shelf.query.copy(named = typed.trim()))
    }
    Column(Modifier.fillMaxSize().pageGround()) {
        IosLargeTitle(view.name) { IosCircle(Icons.Default.Shuffle, "Shuffle", { state.shuffle(view) }, size = 34) }
        IosSearchField(typed, { typed = it }, "Search ${view.name}")
        Filters(shelf.query, genres, { state.filtering = shelf }, shelf::ask)
        Row(Modifier.weight(1f)) {
            Titles(state, server, shelf, ofVideos = view.collectionType.isNullOrEmpty(), Modifier.weight(1f))
            Letters(shelf.query.from) { shelf.ask(shelf.query.copy(from = it)) }
        }
    }
}

@Composable
private fun Filters(q: LibraryQuery, genres: List<String>, more: () -> Unit, ask: (LibraryQuery) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { IosChip(q.count > 0, if (q.count > 0) "Filters (${q.count})" else "Sort and Filter", more) }
        if (q.count > 0) item { IosChip(false, "Clear") { ask(q.widened()) } }
        // What is chosen, each let go of by a tap; then what is chosen most often.
        items(q.chosen(), { it.first }) { (words, without) -> IosChip(true, words) { ask(without) } }
        if (q.seen == null) item { IosChip(false, "Unwatched") { ask(q.copy(seen = Seen.Unwatched)) } }
        if (!q.starred) item { IosChip(false, "Favourites") { ask(q.copy(starred = true)) } }
        items(LibraryOrder.entries) { o -> IosChip(q.sorted == o && q.from == null, o.label) { ask(q.copy(order = o, from = null)) } }
    }
    if (genres.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(genres.filter { it !in q.facets[Facet.Genre].orEmpty() }) { g -> IosChip(false, g) { ask(q.turned(Facet.Genre, g)) } }
    }
}

/** Posters, or wide stills in a library [ofVideos] of no kind, whose titles have no poster. */
@Composable
private fun Titles(state: AppState, server: Server, shelf: LibraryShelf, ofVideos: Boolean, modifier: Modifier) {
    val pages = shelf.pages
    // A new question starts from the top. The same one is come back to where it was left.
    val grid = key(shelf.query) { rememberLazyGridState() }
    ReadOn(pages, grid)
    LazyVerticalGrid(GridCells.Fixed(if (ofVideos) (phoneColumns() - 1).coerceAtLeast(2) else phoneColumns()), modifier, grid, PaddingValues(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(pages.rows, key = { it.id }) { item ->
            if (ofVideos) ItemCard(item, server, CardShape.Wide, fill = true, line = item.timeLeft ?: item.length.orEmpty()) { state.push(Screen.Detail(item.id)) }
            else ItemCard(item, server, CardShape.Poster, fill = true) { state.push(Screen.Detail(item.id)) }
        }
        line { Foot(pages, "Nothing here with these choices.") }
    }
}

/** A–Z down the side: a letter jumps to the titles from there on. */
@Composable
private fun Letters(current: String?, onPick: (String?) -> Unit) {
    LazyColumn(Modifier.padding(end = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        items(listOf(null) + ('A'..'Z').map { it.toString() }) { letter ->
            Text(letter ?: "#", style = MaterialTheme.typography.labelMedium,
                color = if (letter == current) Palette.accent else Palette.textSecondary,
                modifier = Modifier.clickable { onPick(letter) }.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}
