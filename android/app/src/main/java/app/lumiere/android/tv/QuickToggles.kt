package app.lumiere.android.tv

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.Surface
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.api.Item
import app.lumiere.android.clearUpNext
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.Music
import app.lumiere.android.music.PlayPause
import app.lumiere.android.music.cover
import app.lumiere.android.settings.sendDiagnostics
import app.lumiere.android.toggleRoom
import app.lumiere.android.ui.LIconButton
import app.lumiere.android.ui.TimeNow
import app.lumiere.android.ui.Tint
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.frosted
import app.lumiere.android.ui.holdsRemote
import app.lumiere.android.ui.ignoreHeldOk
import app.lumiere.android.ui.pillTint
import app.lumiere.android.ui.pointable
import kotlinx.coroutines.delay

/** Menu held on Home: the switches used most, in a panel at the right. Back puts it away. */
@Composable
fun QuickToggles(state: AppState) {
    if (!state.quickToggles) return
    val settings = state.settings
    val activity = LocalContext.current as? Activity
    val first = remember { FocusRequester() }
    val aside = remember { Animatable(1f) }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) { aside.animateTo(0f, tween(Motion.ms(220))) }
    BackHandler { state.quickToggles = false }

    val switches = listOfNotNull(
        activity?.takeIf { state.privateLibraries.isNotEmpty() }?.let {
            Switch("Private Room", Icons.Default.Lock, state.roomOpen, Tint.purple) { state.quickToggles = false; state.toggleRoom(it) }
        },
        Switch("Reduce Motion", Icons.Default.Animation, settings.reduceMotion, Tint.blue) { settings.reduceMotion = !settings.reduceMotion },
        Switch("Dim at Night", Icons.Default.DarkMode, settings.dimsAtNight, Tint.indigo) { settings.dimsAtNight = !settings.dimsAtNight }.takeIf { Flavor.tv },
        Switch("Night Sound", Icons.Default.NightsStay, settings.nightAuto, Tint.orange) { settings.nightAuto = !settings.nightAuto },
        Switch("Phone Remote", Icons.Default.PhoneIphone, settings.phoneRemote, Tint.green) { settings.phoneRemote = !settings.phoneRemote }.takeIf { Flavor.tv },
        Switch("Diagnostics", Icons.Default.BugReport, false, Tint.grey, state::sendDiagnostics).takeIf { Flavor.tv },
    )
    Box(Modifier.fillMaxSize().ignoreHeldOk().background(Color.Black.copy(alpha = 0.35f)), Alignment.TopEnd) {
        Column(Modifier.holdsRemote().width(380.dp).padding(20.dp).graphicsLayer { translationX = aside.value * size.width }
            .frosted(26).padding(18.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            TimeNow()
            Music.current?.let { Song(state, it) }
            switches.chunked(3).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { c, one -> SwitchButton(one, if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier) }
                }
            }
            if (Music.current != null) SleepChoices()
            // It goes once pressed, and the remote with it: the panel closes too.
            if (settings.watchlist.isNotEmpty()) TvPill({ state.quickToggles = false; state.clearUpNext() }) { Text("Take ${counted(settings.watchlist.size, "title")} off Up Next") }
        }
    }
}

@Composable
private fun Song(state: AppState, song: Item) {
    Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp)).padding(10.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        AlbumArt(cover(song, state.server, 120), Modifier.size(52.dp), 10.dp)
        Column(Modifier.weight(1f)) {
            Text(song.name, maxLines = 1, style = MaterialTheme.typography.titleSmall)
            Text(song.artistLine, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
        LIconButton({ Music.toggle() }) {
            Icon(PlayPause.icon, PlayPause.word, tint = pillTint(Color.White))
        }
        // The panel goes with the song: this button does, and the remote with it.
        LIconButton({ Music.stop(); state.quickToggles = false }) { Icon(Icons.Default.Stop, "Stop", tint = pillTint(Color.White)) }
    }
}

@Composable
private fun SleepChoices() {
    val left = Music.sleepAt?.let { ((it - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) }
    Text("Music sleep timer" + (left?.let { " · $it min left" } ?: ", in minutes"), style = MaterialTheme.typography.labelMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(15, 30, 60).forEach { TvPill({ Music.sleepIn(it) }) { Text("$it") } }
        TvPill({ Music.sleepIn(null) }, selected = Music.sleepAt == null) { Text("Off") }
    }
}

private class Switch(val label: String, val icon: ImageVector, val on: Boolean, val colour: Color, val turn: () -> Unit)

/** In its own colour while it is on, and white with the remote on it. */
@Composable
private fun SwitchButton(switch: Switch, modifier: Modifier) {
    Column(Modifier.width(92.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Surface(switch.turn, modifier.size(74.dp).pointable(onClick = switch.turn), shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(22.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            colors = ClickableSurfaceDefaults.colors(containerColor = if (switch.on) switch.colour else Color.White.copy(alpha = 0.12f), contentColor = Color.White,
                focusedContainerColor = Color.White, focusedContentColor = if (switch.on) switch.colour else Color.Black)) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { TvIcon(switch.icon, switch.label, Modifier.size(30.dp)) }
        }
        Text(switch.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
