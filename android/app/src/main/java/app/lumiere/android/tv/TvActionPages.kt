package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Artwork
import app.lumiere.android.api.Candidate
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.identifySearch
import app.lumiere.android.api.inWords
import app.lumiere.android.api.remoteArtwork
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.AlertButton
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.LField
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvAlertCard
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.focusCard
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// What a card's actions open: a list to add to, a match to choose, a picture to choose, and the question before something is taken away.

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, color = Palette.accent)

@Composable
private fun Saying(text: String) = Text(text, style = MaterialTheme.typography.labelMedium)

/** The playlists or collections there are, and a field to name a new one. */
@Composable
internal fun Picker(state: AppState, title: String, newLabel: String, load: suspend () -> List<Item>, onPick: (Item) -> Unit, onNew: (String) -> Unit) {
    var list by remember { mutableStateOf<Result<List<Item>>?>(null) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { list = tryTo { state.visible(load()) } }
    Heading(title)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LField(name, { name = it }, Modifier.weight(1f), hint = newLabel)
        LButton(enabled = name.isNotBlank(), onClick = { onNew(name.trim()) }) { Text("Add") }
    }
    list?.onFailure { Saying(it.inWords()) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(list?.getOrNull().orEmpty(), key = { it.id }) {
            Text(it.name, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().focusCard { onPick(it) }.padding(horizontal = 12.dp, vertical = 10.dp))
        }
    }
}

/** The movie database's matches for a name and a year, to say which one a title is. */
@Composable
internal fun Identify(server: Server, item: Item, onPick: (Candidate) -> Unit) {
    var name by remember { mutableStateOf(item.name) }
    var year by remember { mutableStateOf(item.year?.toString().orEmpty()) }
    var found by remember { mutableStateOf<Result<List<Candidate>>?>(null) }
    val scope = rememberCoroutineScope()
    fun search() { scope.launch { found = tryTo { server.identifySearch(name, year.toIntOrNull(), item.isSeries) } } }
    LaunchedEffect(Unit) { search() }
    val matches = found?.getOrNull().orEmpty()
    val firstMatch = remember { FocusRequester() }
    val searchButton = remember { FocusRequester() }
    LaunchedEffect(found) {
        delay(80)
        runCatching { if (matches.isEmpty()) searchButton.requestFocus() else firstMatch.requestFocus() }
    }
    Heading("Identify")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LField(name, { name = it }, Modifier.weight(1f), done = ::search)
        LField(year, { year = it.filter(Char::isDigit).take(4) }, Modifier.width(90.dp), keys = KeyboardType.Number, done = ::search)
        LButton(onClick = { search() }, modifier = Modifier.focusRequester(searchButton)) { Text("Search") }
    }
    found?.fold({ if (it.isEmpty()) Saying("Nothing found. Check the name, or the server's movie database key.") }, { Saying(it.inWords()) })
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(matches) { i, c ->
            TvPill({ onPick(c) }, Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstMatch) else Modifier),
                shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    c.image?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.width(50.dp).aspectRatio(2f / 3f)) }
                    Column {
                        Text(listOfNotNull(c.name, c.year?.toString()).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
                        c.overview?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 2) }
                    }
                }
            }
        }
    }
}

/** The pictures the movie databases have of a title, by kind. */
@Composable
internal fun ArtworkPicker(server: Server, item: Item, onPick: (String, Artwork) -> Unit, onRemove: (String) -> Unit) {
    var type by remember { mutableStateOf("Primary") }
    var art by remember(type) { mutableStateOf<Result<List<Artwork>>?>(null) }
    LaunchedEffect(type) { art = tryTo { server.remoteArtwork(item.id, type) } }
    val poster = type == "Primary"
    Heading("Choose or Remove Artwork")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(listOf("Primary" to "Poster", "Backdrop" to "Backdrop", "Logo" to "Logo", "Thumb" to "Thumbnail")) { (kind, label) ->
            LChip(type == kind, { type = kind }, { Text(label) })
        }
    }
    LButton(primary = false, onClick = { onRemove(type) }) { Text("Remove the Current One") }
    art?.fold({ if (it.isEmpty()) Saying("No artwork offered for this.") }, { Saying(it.inWords()) })
    LazyRow(contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(art?.getOrNull().orEmpty(), key = { it.url }) { a ->
            Box(Modifier.width(if (poster) 110.dp else 200.dp).aspectRatio(if (poster) 2f / 3f else 16f / 9f)
                .focusCard { onPick(type, a) }.background(Palette.surfaceRaised)) {
                AsyncImage(a.url, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
        }
    }
}

/** An alert inside the card: Cancel has the remote, the action is in red. */
@Composable
internal fun Confirm(question: String, detail: String, button: String, onNo: () -> Unit, onYes: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TvAlertCard(question, detail, listOf(AlertButton(button, destructive = true, onClick = onYes), AlertButton("Cancel", onClick = onNo)))
    }
}
