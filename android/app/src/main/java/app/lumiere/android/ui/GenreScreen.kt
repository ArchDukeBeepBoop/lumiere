package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.libraryPage

private enum class GenreOrder(val label: String, val by: String, val descending: Boolean) {
    Newest("Newest", "PremiereDate,DateCreated", true),
    Rated("Best Rated", "CommunityRating,SortName", true),
    Title("A–Z", "SortName", false),
}

private data class GenreQuery(val order: GenreOrder, val unwatched: Boolean = false, val starred: Boolean = false)

private const val FILMS_AND_SHOWS = "Movie,Series"

/** The films and shows of a genre, or with [isTag] of a tag. On a TV the best rated leads the page. */
@Composable
fun GenreScreen(state: AppState, name: String, isTag: Boolean) {
    val (genre, tag) = if (isTag) null to name else name to null
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val tv = LocalFormFactor.current.isTv
    var q by kept("query") { mutableStateOf(GenreQuery(if (tv) GenreOrder.Newest else GenreOrder.Rated)) }
    val best = if (!tv) null else answer("best", state.privateLibraries) {
        state.visible(server.libraryPage(userId, null, 0, 24, GenreOrder.Rated.by, true, genre = genre, tag = tag, types = FILMS_AND_SHOWS)).filter { it.backdropTag != null }
    }.value?.firstOrNull()
    GridScreen(state, name, "Nothing in $name with these choices.", asked = q, header = {
        Column {
            best?.let { Lead(it, name, server) }
            Row(Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GenreOrder.entries.forEach { order -> LChip(q.order == order, { q = q.copy(order = order) }, { Text(order.label) }) }
                LChip(q.unwatched, { q = q.copy(unwatched = !q.unwatched) }, { Text("Unwatched") })
                LChip(q.starred, { q = q.copy(starred = !q.starred) }, { Text("Favourites") })
            }
        }
    }) { start, count ->
        server.libraryPage(userId, null, start, count, q.order.by, q.order.descending, genre = genre, unwatched = q.unwatched,
            favourites = q.starred, tag = tag, types = FILMS_AND_SHOWS)
    }
}

@Composable
private fun Lead(title: Item, genre: String, server: Server) {
    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp))) {
        Cover(imageFor(title, server, CardShape.Wide, 1920), null, Modifier.fillMaxSize(), large = true)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))))
        Column(Modifier.align(Alignment.BottomStart).padding(22.dp), Arrangement.spacedBy(6.dp)) {
            Text("Top rated in $genre", style = TvType.meta)
            TitleLogo(title, server, Modifier.height(70.dp).fillMaxWidth(0.4f)) { Text(title.name, style = TvType.strip) }
        }
    }
}
