package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.detailOf
import app.lumiere.android.playing
import app.lumiere.android.tv.TvTour
import coil.Coil
import coil.request.ImageRequest
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the remote is on Home. With no [row] it is at the top of the page: on the spotlight, or in the menu over it. */
internal class OnHome {
    var row by mutableStateOf<String?>(null)
        private set
    var card by mutableStateOf<HomeCard?>(null)
        private set
    /** How far along the row. */
    var along = 0
        private set
    /** The title the spotlight is on. */
    var title by mutableStateOf<String?>(null)

    private val spots = mutableMapOf<String, FocusRequester>()
    private val left = mutableMapOf<String, Int>()

    /** The card of [row] the remote comes to: the one it left, or the first of a row it has not been in. */
    fun wayInto(row: HomeRow): Int = minOf(left[row.key] ?: 0, row.cards.lastIndex)

    fun spot(row: String, along: Int): FocusRequester = spots.getOrPut("$row $along") { FocusRequester() }

    fun on(row: HomeRow, along: Int) { this.row = row.key; card = row.cards.getOrNull(along); this.along = along; left[row.key] = along }
    fun atTop() { row = null; card = null }
}

/** What the TV makes of Home, by its settings. */
private fun plan(state: AppState): HomePlan = with(state.settings) {
    HomePlan(tvRowOrder.filter { it !in tvRowsHidden }, tvUpNextMerged, homeRows, leadsWithResume = true, shelves = state.shelves,
        play = ::playing, open = ::detailOf)
}

/**
 * Home on a TV: the spotlight, then the rows. The page only moves for the remote going from one row to another, and brings
 * each to the same line, under what is told of the chosen card.
 */
@Composable
internal fun TvHome(state: AppState, asked: HomeTitles) {
    val server = state.server ?: return
    val page = homePage(state, asked) { plan(state) }
    val at = kept("remote") { OnHome() }
    val rows = page.rows
    val titles = page.spotlight
    val shown = titles.indexOfFirst { it.id == at.title }.coerceAtLeast(0)
    val title = titles.getOrNull(shown)
    val list = rememberLazyListState()
    val play = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var climbing by remember { mutableStateOf<Job?>(null) }
    // The tour has the remote until it is done with.
    if (title != null && (state.settings.tvTourShown || Flavor.quest)) StartOn(play, after = 200)

    suspend fun climb() {
        list.animateScrollToItem(0)
        delay(80)
        runCatching { (if (title != null) play else at.spot(rows.first().key, 0)).requestFocus() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        val wide = maxWidth
        SpotlightPicture(state, server, title, titles.getOrNull((shown + 1) % titles.size.coerceAtLeast(1)), at.row == null)
        SteeredPage {
            LazyColumn(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                val up = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                when {
                    !up || at.row == null || at.row != rows.firstOrNull()?.key -> false
                    title != null -> { if (climbing?.isActive != true) climbing = scope.launch { climb() }; true }
                    Flavor.quest -> false
                    else -> { state.tvMenuOpen = true; true }
                }
            }, list, PaddingValues(top = if (title == null) tall * TvSpace.landing else 0.dp, bottom = tall * 0.74f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title != null) item("spotlight") {
                    Spotlight(state, server, title, shown, titles.size, page.news, at.row == null && !state.tvMenuOpen, play,
                        Modifier.height(tall * TvSpace.banner * state.heroShare).onFocusChanged { if (it.hasFocus) at.atTop() }) { by -> at.title = titles[(shown + by).mod(titles.size)].id }
                }
                items(rows, key = { it.key }) { TvRow(state, server, it, wide, at) }
            }
        }
        Steering(list, rows, if (title != null) 1 else 0, at)
        RowAhead(server, rows, at, wide)
        Told(state, server, page, at, title, Modifier.fillMaxWidth().height(tall * TvSpace.strip))
        OverPage { TvTour(state) }
    }

    val place = LocalPlace.current
    // A card marked as watched goes from under the remote. It goes on to the one now in its place, or to the top with the last of its row.
    LaunchedEffect(rows, state.actionsFor == null) {
        val row = at.row ?: return@LaunchedEffect
        if (state.actionsFor != null) return@LaunchedEffect
        delay(300)
        if (place.held) return@LaunchedEffect
        val last = rows.firstOrNull { it.key == row }?.cards?.lastIndex
        if (last != null) runCatching { at.spot(row, minOf(at.along, last)).requestFocus() } else climb()
    }
}

/** [heads]: what stands in the list before the rows. */
@Composable
private fun Steering(list: LazyListState, rows: List<HomeRow>, heads: Int, at: OnHome) {
    // With no spotlight the list's own top is that far down.
    SteeredList(list, rows.indexOfFirst { it.key == at.row }.takeIf { it >= 0 }?.plus(heads), if (heads == 0) 0f else TvSpace.landing)
    LaunchedEffect(at.row == null) { if (at.row == null) { delay(50); list.animateScrollToItem(0) } }
}

/** What the page's top says of the chosen card, and what the remote's other buttons and the menu go by. */
@Composable
private fun Told(state: AppState, server: Server, page: HomePage, at: OnHome, spotlit: Item?, modifier: Modifier) {
    // As its row has it now: it may have been edited or watched since the remote came to it.
    val card = at.card?.let { was -> page.rows.firstOrNull { it.key == at.row }?.cards?.firstOrNull { it.key == was.key } ?: was }
    StripOverlay(card?.picture, server, modifier, card != null, card?.name.takeIf { card?.item == null })
    val chosen = if (card == null) spotlit else card.item
    DisposableEffect(chosen) {
        state.focusedItem = chosen
        onDispose { if (state.focusedItem === chosen) state.focusedItem = null }
    }
    SideEffect { state.upNextTop = page.rows.firstOrNull { it.look == HomeRow.Look.UpNext }?.cards?.first()?.item }
}

/** Fetches the first pictures of the row below, which is still off the screen. Two rows show under the spotlight, so from there it is the third. */
@Composable
private fun RowAhead(server: Server, rows: List<HomeRow>, at: OnHome, screen: Dp) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val form = LocalFormFactor.current
    LaunchedEffect(at.row, rows) {
        // A row gone through quickly is not worth fetching beyond.
        delay(150)
        val row = rows.getOrNull(if (at.row == null) 2 else rows.indexOfFirst { it.key == at.row } + 1) ?: return@LaunchedEffect
        val width = with(density) { row.look.pictureWidth(screen).roundToPx() }
        val height = (width / row.look.shape.ratio).roundToInt()
        row.cards.take(6).mapNotNull { card -> card.picture?.let { cardPicture(it, server, row.look.shape, form) } }.forEach {
            Coil.imageLoader(context).enqueue(ImageRequest.Builder(context).data(it).size(width, height).build())
        }
    }
}
