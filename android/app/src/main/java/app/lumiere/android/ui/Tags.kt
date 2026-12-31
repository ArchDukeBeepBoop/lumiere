package app.lumiere.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.incomplete
import app.lumiere.android.ui.NotAllThere

/** How many tags are shown before the rest are asked for. */
private const val FEW = 14

/** A title's genres and tags. Each leads to everything that shares it. */
internal fun tagsOf(item: Item): List<Screen.Genre> =
    item.genres.map { Screen.Genre(it) } + item.tags.filter { tag -> item.genres.none { it.equals(tag, ignoreCase = true) } }.map { Screen.Genre(it, tag = true) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Tags(state: AppState, item: Item, modifier: Modifier) {
    val all = tagsOf(item)
    if (all.isEmpty()) return
    var whole by remember(item.id) { mutableStateOf(false) }
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        if (!LocalFormFactor.current.isTv) Text("Tags", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            all.take(if (whole) all.size else FEW).forEach { tag -> LChip(false, { state.push(tag) }) { Text(tag.name) } }
            if (!whole && all.size > FEW) LChip(false, { whole = true }) { Text("${all.size - FEW} more") }
        }
    }
}

/** That a title's file is not all there, over its story, where it is chosen to be played. */
@Composable
internal fun NotAllThere(item: Item) {
    val said = item.incomplete ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Warning, null, Modifier.size(18.dp), Palette.danger)
        Text(said, style = MaterialTheme.typography.bodyMedium, color = Palette.textPrimary)
    }
}
