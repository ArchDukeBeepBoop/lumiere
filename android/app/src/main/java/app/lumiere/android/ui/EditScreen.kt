package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Details
import app.lumiere.android.api.details
import app.lumiere.android.api.inWords
import app.lumiere.android.api.saveDetails
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.launch

/** What a title says of itself, and a song's words, changed by hand. */
@Composable
fun EditScreen(state: AppState, id: String) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val scope = rememberCoroutineScope()
    // Read once: asked for again on coming back to the app, it would take away what has been typed.
    var was by remember { mutableStateOf<Details?>(null) }
    var now by remember { mutableStateOf<Details?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { tryTo { server.details(userId, id) }.onSuccess { was = it; now = it }.onFailure { problem = it.inWords() } }

    fun save(before: Details, after: Details) {
        problem = after.problem(before)
        if (problem == null) scope.launch {
            tryTo { server.saveDetails(id, before, after) }.onSuccess { state.pop() }.onFailure { problem = "Not saved. ${it.inWords()}" }
        }
    }

    val form = LocalFormFactor.current
    LazyColumn(Modifier.fillMaxSize().background(Palette.canvas), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = form.gutter, end = form.gutter, top = if (form.isTv) form.gutter else 0.dp, bottom = form.gutter)) {
        item { if (form.isTv) Text("Edit Details", style = TvType.title) else IosLargeTitle("Edit Details", 0.dp) }
        now?.let { d ->
            fields(d) { now = it }
            item {
                val save = remember { WayIn() }
                Row(Modifier.entered(save).focusGroup(), Arrangement.spacedBy(10.dp)) {
                    LButton({ was?.let { save(it, d) } }, Modifier.wayIn(save)) { Text("Save") }
                    LButton({ state.pop() }, primary = false) { Text("Cancel") }
                }
            }
        }
        problem?.let { item { Text(it, color = Palette.danger, style = MaterialTheme.typography.bodyMedium) } }
    }
}

private fun LazyListScope.fields(d: Details, set: (Details) -> Unit) {
    item { LField(d.name, { set(d.copy(name = it)) }, label = "Title") }
    item { LField(d.sortName, { set(d.copy(sortName = it)) }, label = "Sort as") }
    item { LField(d.year, { set(d.copy(year = it.filter(Char::isDigit).take(4))) }, label = "Year", keys = KeyboardType.Number) }
    item { LField(d.genres, { set(d.copy(genres = it)) }, label = "Genres, separated by commas") }
    item { LField(d.overview, { set(d.copy(overview = it)) }, label = "Story", lines = 5) }
    d.lyrics?.let { words ->
        item { LField(words, { set(d.copy(lyrics = it)) }, label = "Lyrics. A time in front of a line, as [01:23.45], is kept.", lines = 8) }
    }
}
