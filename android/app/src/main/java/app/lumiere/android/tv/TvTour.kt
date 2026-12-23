package app.lumiere.android.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.frosted
import app.lumiere.android.ui.holdsRemote

private val pages = listOf(
    "Around Lumiere" to "Back opens the menu, and so does Left from the first poster of a row. Hold OK on a poster for more: mark it watched, add it to Favourites, or download it.",
    "While watching" to "Left and Right skip ten seconds. Hold one to move faster, then press OK to play from there. " +
        "OK pauses. Up goes to the buttons for subtitles and sound, and Down to the chapters and episodes.",
    "The Menu button" to "During a film, Menu opens speed, picture, sound and the sleep timer. Back closes whatever is open.",
)

/** What the remote does, told once on a TV's first open. Settings can show it again. The headset has no remote. */
@Composable
fun TvTour(state: AppState) {
    if (state.settings.tvTourShown || Flavor.quest) return
    var at by remember { mutableIntStateOf(0) }
    val next = remember { FocusRequester() }
    val done = { state.settings.tvTourShown = true }
    val last = at == pages.lastIndex
    LaunchedEffect(at) { runCatching { next.requestFocus() } }
    BackHandler(onBack = done)
    Box(Modifier.fillMaxSize().background(Palette.overPage), Alignment.Center) {
        Column(Modifier.holdsRemote().widthIn(max = 640.dp).frosted().padding(32.dp), Arrangement.spacedBy(16.dp)) {
            Text("${at + 1} of ${pages.size}", style = MaterialTheme.typography.labelMedium, color = Palette.accent)
            Text(pages[at].first, style = MaterialTheme.typography.headlineLarge)
            Text(pages[at].second, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LButton({ if (last) done() else at++ }, Modifier.focusRequester(next)) { Text(if (last) "Start Watching" else "Next") }
                if (!last) LButton(done, primary = false) { Text("Skip") }
            }
        }
    }
}
