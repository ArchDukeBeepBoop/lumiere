package app.lumiere.android.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.PrefNames
import app.lumiere.android.isAnime
import app.lumiere.android.roomLook
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.cards.CardStyle
import app.lumiere.android.ui.holdsClips
import app.lumiere.android.videoLibraries

/** What each library's titles are drawn as. One of loose videos keeps its frames. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryCards(state: AppState) {
    val p = state.settings
    val libraries = state.videoLibraries.filter { !it.holdsClips }
    if (libraries.isEmpty()) Text("Open Home once to list the libraries.", style = MaterialTheme.typography.bodyMedium)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        libraries.forEach { library ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(library.name, style = MaterialTheme.typography.titleMedium)
                val now = CardStyle.of(library, p.cardStyles)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardStyle.choices.forEach { style ->
                        LChip(style == now, {
                            val usual = CardStyle.usual(library.collectionType == "tvshows", library.isAnime)
                            p.cardStyles = CardStyle.storing(style.takeIf { it != usual }, library.id, p.cardStyles)
                        }) { Text(style.title) }
                    }
                }
            }
        }
    }
}

/** What was changed in Settings lately, each with a way back to what it was. */
@Composable
internal fun ChangedLately(state: AppState) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val p = state.settings
    p.lately().forEach { (key, now, was) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(PrefNames.of(key), style = MaterialTheme.typography.bodyLarge)
                Text("$now, was $was", style = MaterialTheme.typography.labelMedium)
            }
            LButton({ p.undo(key); if (state.roomOpen) state.roomLook() }, primary = false) { Text("Undo") }
        }
    }
}
