package app.lumiere.android.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.sizeInWords

/** What could go, the watched first and chosen already, with what it would free. */
@Composable
fun MakeRoomScreen(state: AppState) {
    val shelf = downloadShelf(state)
    val clearing = remember(shelf) { Clearing(shelf.all) }
    // By title and not by show: a show may be half watched, and stand in both lists.
    var turned by remember { mutableStateOf(emptySet<String>()) }
    fun goes(batch: Batch, watched: Boolean) = watched != (key(batch, watched) in turned)
    val going = clearing.watched.filter { goes(it, true) } + clearing.unwatched.filter { goes(it, false) }
    val first = remember { FocusRequester() }
    StartOn(first, shelf.saved.isNotEmpty())

    DownloadsPage("Make Room") {
        item { Storage(state) }
        if (shelf.saved.isEmpty()) item { Said("There is nothing here to remove.", Modifier.padding(top = 12.dp)) }
        else item {
            Box(Modifier.padding(vertical = 8.dp).focusRequester(first)) {
                LButton({
                    val ids = going.flatMap { batch -> batch.items.map { it.id } }.toSet()
                    state.letGo(shelf.saved.filter { it.id in ids }.map { it.download })
                    turned = emptySet()
                }, enabled = going.isNotEmpty()) { Text(if (going.isEmpty()) "Nothing Chosen" else "Free ${sizeInWords(going.sumOf { it.bytes })}") }
            }
        }
        for ((title, batches, watched) in listOf(Triple("Watched", clearing.watched, true), Triple("Not Watched Yet", clearing.unwatched, false))) {
            if (batches.isEmpty()) continue
            item(title) { Heading(title) }
            items(batches, { key(it, watched) }) { batch ->
                BatchRow(state, batch, goes(batch, watched)) { key(batch, watched).let { turned = if (it in turned) turned - it else turned + it } }
            }
        }
    }
}

private fun key(batch: Batch, watched: Boolean) = "${batch.id} $watched"
