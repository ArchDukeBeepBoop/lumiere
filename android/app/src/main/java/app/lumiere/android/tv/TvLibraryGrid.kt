package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.is3D
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Foot
import app.lumiere.android.ui.ItemCard
import app.lumiere.android.ui.LibraryShelf
import app.lumiere.android.ui.LocalPlace
import app.lumiere.android.ui.ReadOn
import app.lumiere.android.ui.SteeredGrid
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.TitleLogo
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.acrossThePage
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.line
import app.lumiere.android.ui.now
import kotlinx.coroutines.delay

/**
 * A library's posters, steered as Home's rows are: each new line settles at the top of the grid, and moving along a line
 * never scrolls. With nothing chosen over it, a featured title and what was added lately lead. [onStrip] is told of the
 * chosen title once the grid is past its first line.
 */
@Composable
internal fun TvLibraryGrid(state: AppState, view: Item, shelf: LibraryShelf, onStrip: (Item?) -> Unit) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val q = shelf.query
    val pages = shelf.pages
    val latest = answer("latest ${view.id}") {
        state.visible(server.latest(userId, view.id)).distinctBy { it.seriesId ?: it.id }.take(14)
    }.value.orEmpty().takeIf { q.plain }.orEmpty()
    val leads = latest.filter { it.backdropTag != null }.take(3)
    val heads = (if (leads.isEmpty()) 0 else 1) + (if (latest.isEmpty()) 0 else 1)

    // A new question starts from the top. The same one is come back to where it was left.
    val grid = key(q) { rememberLazyGridState() }
    val first = remember { FocusRequester() }
    var chosen by remember { mutableStateOf<Item?>(null) }
    var at by remember { mutableStateOf<Int?>(null) }
    var holds by remember { mutableStateOf(false) }
    ReadOn(pages, grid)
    SteeredGrid(grid, at, landing = 0.02f)

    // The remote starts on what leads the page, which may come after the first titles have.
    val place = LocalPlace.current
    LaunchedEffect(q, pages.rows.isNotEmpty(), leads.isNotEmpty()) {
        if (place.returning || pages.rows.isEmpty()) return@LaunchedEffect
        if (grid.firstVisibleItemIndex <= heads) grid.scrollToItem(0)
        delay(80)
        runCatching { first.requestFocus() }
    }
    val deep by remember(grid) { derivedStateOf { holds && grid.firstVisibleItemIndex > 0 } }
    LaunchedEffect(chosen, deep, pages.rows) { onStrip(pages.rows.now(chosen).takeIf { deep }) }

    SteeredPage {
        LazyVerticalGrid(GridCells.Fixed(state.settings.libraryColumns), Modifier.fillMaxSize().onFocusChanged { holds = it.hasFocus }, grid,
            contentPadding = PaddingValues(start = TvSpace.margin, end = TvSpace.margin, top = 12.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap), verticalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
            if (leads.isNotEmpty()) line("featured") {
                Featured(state, server, view.name, leads, Modifier.focusRequester(first).onFocusChanged { if (it.hasFocus) at = 0 }) { chosen = it }
            }
            if (latest.isNotEmpty()) line("latest") {
                Column(Modifier.acrossThePage().onFocusChanged { if (it.hasFocus) at = heads - 1 }) {
                    TitleRow("Recently Added", latest, server, CardShape.Poster, { chosen = it }) { state.push(Screen.Detail(it.id)) }
                    Text("All", Modifier.padding(start = TvSpace.margin, top = 10.dp), style = TvType.row)
                }
            }
            itemsIndexed(pages.rows, key = { _, title -> title.id }) { i, title ->
                Box(Modifier.onFocusChanged { if (it.hasFocus) at = heads + i }
                    .then(if (i == 0 && leads.isEmpty()) Modifier.focusRequester(first) else Modifier)) {
                    ItemCard(title, server, CardShape.Poster, onFocus = { chosen = it }, fill = true,
                        badge = "3D".takeIf { state.is3D(title) }) { state.push(Screen.Detail(title.id)) }
                }
            }
            line { Foot(pages, "Nothing here with these choices.") }
        }
    }
}

/** One of the newest titles across the top of its library. Left and right turn through them. */
@Composable
private fun Featured(state: AppState, server: Server, library: String, titles: List<Item>, modifier: Modifier, onFocus: (Item) -> Unit) {
    var page by kept("featured $library") { mutableIntStateOf(0) }
    val shown = page % titles.size
    val title = titles[shown]
    Box(modifier.fillMaxWidth().height(160.dp)
        .onPreviewKeyEvent { e ->
            val by = when (e.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                KeyEvent.KEYCODE_DPAD_LEFT -> titles.size - 1
                else -> 0
            }
            val turns = by > 0 && titles.size > 1 && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
            if (turns) page = (shown + by) % titles.size
            turns
        }
        .focusCard({ onFocus(title) }) { state.push(Screen.Detail(title.id)) }) {
        Cover(imageFor(title, server, CardShape.Wide, 1920), title.name, Modifier.fillMaxSize(), large = true)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text("New in $library", style = TvType.meta)
            TitleLogo(title, server, Modifier.padding(vertical = 4.dp).height(64.dp).width(300.dp)) { Text(title.heading, style = TvType.strip) }
            if (titles.size > 1) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(titles.size) { i -> Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == shown) 1f else 0.35f))) }
            }
        }
    }
}
