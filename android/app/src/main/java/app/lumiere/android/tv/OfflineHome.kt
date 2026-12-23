package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.cache.OfflineShelves
import app.lumiere.android.downloads.arrivalsOf
import app.lumiere.android.downloads.shownDownloads
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.PendingMark
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.counted
import kotlinx.coroutines.launch

/** Home while the Mac doesn't answer and nothing of it was saved: what is downloaded still plays, and the Mac is sent a wake-up. */
@Composable
fun OfflineHome(state: AppState, problem: String, retry: () -> Unit) {
    val scope = rememberCoroutineScope()
    val wake = state.settings.wakeAddress
    val first = remember { FocusRequester() }
    var note by remember { mutableStateOf(problem) }
    fun wakeMac() = scope.launch { note = if (Wake.send(wake)) "The Mac was sent a wake-up. It takes a few seconds to answer." else "The wake-up couldn't be sent." }
    LaunchedEffect(Unit) { if (wake.isNotEmpty()) wakeMac() }
    StartOn(first)

    val marks = state.ledger.version.intValue
    val arrivals = arrivalsOf(state.downloads)
    val saved = remember(arrivals, marks, state.roomOpen) {
        state.shownDownloads().filter { arrivals?.get(it.id)?.saved == true }.map { state.ledger.apply(it.item, trustServer = false) }
    }
    val lastSeen: (String) -> Long = { state.ledger.get(it)?.at ?: 0L }
    val resume = remember(saved) { OfflineShelves.resume(saved, lastSeen) }
    val next = remember(saved) { OfflineShelves.upNext(saved, lastSeen) }
    val waiting = remember(marks) { state.ledger.waiting }

    Column(Modifier.fillMaxSize().background(Palette.ground).padding(56.dp), Arrangement.spacedBy(16.dp)) {
        Text("Can't reach the Mac", style = MaterialTheme.typography.headlineLarge)
        Text(note, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LButton(retry, Modifier.focusRequester(first)) { Text("Try Again") }
            if (wake.isNotEmpty()) LButton({ wakeMac() }, primary = false) { Text("Wake the Mac") }
        }
        if (wake.isEmpty()) Text("Lumiere can wake the Mac from here. Turn on Wake for network access in the Mac's Energy settings.", style = MaterialTheme.typography.labelMedium)
        if (waiting > 0) Text("${counted(waiting, "watched mark")} will be sent when the Mac answers.", style = MaterialTheme.typography.labelMedium)
        Titles("Continue Watching", resume, state)
        Titles("Up Next", next, state)
        Titles("Downloaded", saved - resume.toSet() - next.toSet(), state)
    }
}

@Composable
private fun Titles(title: String, items: List<Item>, state: AppState) {
    if (items.isEmpty()) return
    Text(title, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
    LazyRow(contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.id }) { item ->
            LButton({ state.push(Screen.Player(item.id, null)) }, Modifier.width(300.dp), primary = false) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PendingMark(item.id)
                    Text(listOfNotNull(item.heading, item.episodeLabel).joinToString(" · "), maxLines = 1)
                }
            }
        }
    }
}
