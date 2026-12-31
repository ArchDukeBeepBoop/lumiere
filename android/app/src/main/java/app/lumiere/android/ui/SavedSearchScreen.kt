package app.lumiere.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.SavedSearch
import app.lumiere.android.api.byIds
import java.text.DateFormat
import java.util.Date

/** What a search found, as it was kept in this room. */
@Composable
fun SavedSearchScreen(state: AppState, words: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    // Held here, so that the page has its titles until it has gone once the search is deleted.
    val saved = remember(words) { state.savedSearches.named(words, state.roomOpen) } ?: return
    GridScreen(state, saved.words, "None of these titles are in the library any more.", header = { shown ->
        Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
            Text(aboutSaved(saved, shown.size), style = IosType.footnote, color = Palette.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LChip(false, { state.savedSearches.again = saved.words; state.pop() }) { Text("Search Again") }
                LChip(false, {
                    state.question = Question("Delete this saved search?", "The titles in it stay in the library.", "Delete") {
                        state.savedSearches.remove(saved.words, state.roomOpen)
                        state.pop()
                    }
                }) { Text("Delete") }
            }
        }
    }) { start, count -> server.byIds(userId, saved.ids.drop(start).take(count)) }
}

/** [shown]: how many of them are still here. None says nothing of it: they may not have come yet. */
internal fun aboutSaved(saved: SavedSearch, shown: Int): String = listOfNotNull(
    counted(saved.ids.size, "title"), "saved ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(saved.at))}",
    (saved.ids.size - shown).takeIf { shown > 0 && it > 0 }?.let { "$it no longer here" },
).joinToString(" · ")
