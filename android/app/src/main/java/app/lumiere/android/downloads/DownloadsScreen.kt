@file:OptIn(ExperimentalFoundationApi::class)

package app.lumiere.android.downloads

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Follow
import app.lumiere.android.ui.LTextButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.LocalInTvLibrary
import app.lumiere.android.ui.NothingHere
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.rememberTvScroll
import app.lumiere.android.ui.sizeInWords

/** What is saved on this device and what is still coming. */
@Composable
fun DownloadsScreen(state: AppState) {
    if (!LocalFormFactor.current.isTv) return PhoneDownloads(state)
    val gutter = LocalFormFactor.current.gutter
    val downloads = state.downloads
    val shown = state.shownDownloads()
    val arrivals = arrivalsOf(downloads)
    val first = remember { FocusRequester() }
    // Once it is known what can be played: until then a line has only its Remove.
    StartOn(first, arrivals != null)
    // A list of lines: it moves only as far as the one chosen needs.
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
        Column(Modifier.fillMaxSize().background(Palette.ground)) {
            if (!LocalInTvLibrary.current) Text("Downloaded", Modifier.padding(start = gutter, top = 28.dp, bottom = 14.dp), style = TvType.title)
            if (shown.isEmpty()) NothingHere("Nothing saved yet. Hold OK on a film or an episode and choose Download. It then plays without the Mac.")
            else SpaceUsed(state, Modifier.padding(horizontal = gutter))
            LazyColumn(contentPadding = PaddingValues(start = gutter, end = gutter, top = 8.dp, bottom = 96.dp)) {
                items(shown, key = { it.id }) { Line(state, it, arrivals?.get(it.id), if (it === shown.first()) Modifier.focusRequester(first) else Modifier) }
            }
        }
    }
}

@Composable
private fun SpaceUsed(state: AppState, modifier: Modifier) {
    val used = state.downloads.usedBytes()
    val cap = state.settings.downloadCapGb
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text(if (cap > 0) "${sizeInWords(used)} of $cap GB used" else "${sizeInWords(used)} used", style = MaterialTheme.typography.labelMedium)
        if (cap > 0) LinearProgressIndicator({ (used / (cap * 1e9f)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Line(state: AppState, download: Download, arrival: Arrival?, start: Modifier) {
    val item = lastLeft(state, download)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(160.dp).aspectRatio(CardShape.Wide.ratio).clip(RoundedCornerShape(8.dp)).background(Palette.surface), Alignment.Center) {
            Cover(state.server?.let { imageFor(item, it, CardShape.Wide, 320) }, null, Modifier.matchParentSize(), hidden = state.settings.hides(item))
            CardMarks(item)
            if (arrival?.stage == Arrival.Stage.Coming) CircularProgressIndicator({ arrival.share }, Modifier.size(36.dp), color = Palette.accent, strokeWidth = 3.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(item.heading, style = MaterialTheme.typography.titleMedium)
            state.settings.unspoiled(item).episodeLine?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            Text(howItIs(item, download, arrival), style = MaterialTheme.typography.labelMedium,
                color = if (arrival?.stage == Arrival.Stage.Failed) Palette.accent else Color.Unspecified)
        }
        val plays = arrival?.saved == true
        val focus = LocalFocusManager.current
        if (plays) LTextButton({ state.push(Screen.Player(download.id, null)) }, start) { Text("Play") }
        // The remote goes on to the next line before this one leaves from under it.
        LTextButton({ focus.moveFocus(FocusDirection.Down) || focus.moveFocus(FocusDirection.Up); state.letGo(download) }, if (plays) Modifier else start) { Text("Remove") }
    }
}

/** The title as this device last left it, Mac or no Mac. */
@Composable
internal fun lastLeft(state: AppState, download: Download): Item {
    state.ledger.version.intValue
    return state.ledger.apply(download.item, trustServer = false)
}

internal fun howItIs(item: Item, download: Download, arrival: Arrival?): String = when (arrival?.stage) {
    null -> ""
    Arrival.Stage.Saved -> listOfNotNull(if (item.played) "Watched" else item.timeLeft, sizeInWords(download.file.length())).joinToString(" · ")
    Arrival.Stage.Coming -> "Downloading · ${(arrival.share * 100).toInt()}%"
    Arrival.Stage.Waiting -> "Waiting for Wi-Fi or the Mac"
    Arrival.Stage.Failed -> "It didn't finish. Remove it, then download it again."
}
