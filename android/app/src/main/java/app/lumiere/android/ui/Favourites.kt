package app.lumiere.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.favourites
import app.lumiere.android.open
import app.lumiere.android.tv.TitleRow
import java.time.LocalDate
import kotlin.random.Random

/** The top of Favourites: shelves worth coming back to. Each title is on one of them. */
internal class FavouriteShelves(val keepGoing: List<Item>, val waiting: List<Item>, val episodes: List<Item>) {
    companion object {
        /** Sorted out of everything starred. [day] turns what is still waiting into another order, the same all day. */
        fun of(starred: List<Item>, day: Long): FavouriteShelves {
            val titles = starred.filter { it.isSeries || it.type == "Movie" }
            val (begun, waiting) = titles.filter { !it.played }.partition { it.positionTicks > 0 || (it.episodesWatched ?: 0) > 0 || it.lastPlayed != null }
            return FavouriteShelves(begun.sortedByDescending { it.lastPlayed.orEmpty() }.take(ROW),
                waiting.sortedBy { it.id }.shuffled(Random(day)).take(ROW),
                starred.filter { it.isEpisode || it.type == "Video" }.sortedWith(compareBy({ it.seriesName.orEmpty() }, { it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }, { it.name })))
        }

        private const val ROW = 20
    }
}

/** How the wall of titles under the shelves is ordered. */
private enum class FavouriteOrder(val label: String, val by: String, val descending: Boolean) {
    Title("A–Z", "SortName", false), Added("Recently Added", "DateCreated,SortName", true),
    Newest("Newest", "PremiereDate,DateCreated", true), Rated("Highest Rated", "CommunityRating,SortName", true),
}

/** Everything starred: what to pick up, what still waits, the starred episodes, then a wall of titles. */
@Composable
fun FavouritesScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val side = LocalFormFactor.current.let { if (it.isTv) TvSpace.margin else it.gutter }
    var order by kept("order") { mutableStateOf(FavouriteOrder.Title) }
    val starred = answer("starred") { server.favourites(userId, 0, 2_000) }.value.orEmpty()
    val changes = LocalChanges.current
    val shelves = remember(starred, state.privateLibraries, state.roomOpen, changes) { FavouriteShelves.of(state.wanted(starred), LocalDate.now().toEpochDay()) }
    GridScreen(state, "Favourites", "Nothing starred yet. Choose Favourite on a title or an album.", asked = order, headed = true, header = {
        if (starred.isNotEmpty()) Column {
            FavouriteShelf("Keep Going", shelves.keepGoing, server, CardShape.Wide, { state.open(it) })
            FavouriteShelf("Waiting for You", shelves.waiting, server, CardShape.Poster, { state.open(it) })
            FavouriteShelf("Starred Episodes", shelves.episodes, server, CardShape.Wide, { state.open(it) })
            Row(Modifier.acrossThePage(side).padding(top = 14.dp, bottom = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = side), Arrangement.spacedBy(10.dp)) {
                FavouriteOrder.entries.forEach { o -> LChip(order == o, { order = o }, { Text(o.label) }) }
            }
        }
    }) { start, count -> server.favourites(userId, start, count, "Movie,Series,BoxSet,MusicAlbum", order.by, order.descending) }
}

/** It bleeds to the page's edges, out of the grid's own margin. */
@Composable
private fun FavouriteShelf(name: String, items: List<Item>, server: Server, shape: CardShape, open: (Item) -> Unit) {
    if (items.isEmpty()) return
    val form = LocalFormFactor.current
    Box(Modifier.acrossThePage(if (form.isTv) TvSpace.margin else form.gutter)) {
        if (form.isTv) TitleRow(name, items, server, shape, open = open)
        else PhoneRow(name) { items(items, key = { it.id }) { ItemCard(it, server, shape, line = it.timeLeft ?: it.episodeLine ?: it.year?.toString().orEmpty()) { open(it) } } }
    }
}
