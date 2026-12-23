package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.worksOf
import app.lumiere.android.ui.NothingHere
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.SteeredList
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer

/** The most any one person is asked for at once. */
private const val WORKS = 500

/** A person: their picture and a few lines about them, then what of theirs is in the library. */
@Composable
fun TvPersonScreen(state: AppState, id: String, name: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    // The page does without these if they don't come: it still has the name.
    val person = answer("person") { server.item(userId, id) }.value
    val works = answer("works", state.privateLibraries) { state.visible(server.worksOf(userId, id, 0, WORKS)) }
    val rows = remember(works.value) { worksInRows(works.value.orEmpty()) }
    val list = rememberLazyListState()
    var at by remember { mutableStateOf<Int?>(null) }
    SteeredList(list, at, landing = 0.3f)
    SteeredPage {
        LazyColumn(Modifier.fillMaxSize().background(Palette.ground), list, PaddingValues(top = 36.dp, bottom = 300.dp)) {
            item("person") {
                Row(Modifier.padding(horizontal = TvSpace.margin), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
                    Portrait(name, server.imageUrl(id, "Primary", person?.primaryTag, 320), Modifier.size(120.dp))
                    Column(Modifier.widthIn(max = 760.dp), Arrangement.spacedBy(8.dp)) {
                        Text(name, style = TvType.title)
                        person?.overview?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            works.problem?.let { problem -> item("problem") { Unanswered(problem, again = works::again) } }
            if (works.value?.isEmpty() == true) item("none") { NothingHere("Nothing here with $name.") }
            rows.forEachIndexed { r, (title, items) ->
                item(title) {
                    Box(Modifier.padding(top = 8.dp).onFocusChanged { if (it.hasFocus) at = r + 1 }) { TitleRow(title, items, server) { state.push(Screen.Detail(it.id)) } }
                }
            }
        }
    }
}

/** The best rated first, then everything by kind. */
internal fun worksInRows(works: List<Item>): List<Pair<String, List<Item>>> = listOf(
    "Known For" to works.filter { it.communityRating != null }.sortedByDescending { it.communityRating }.take(10),
    "Movies" to works.filter { it.type == "Movie" },
    "TV Shows" to works.filter { it.isSeries },
    "Videos" to works.filter { it.type == "Video" },
).filter { it.second.isNotEmpty() }
