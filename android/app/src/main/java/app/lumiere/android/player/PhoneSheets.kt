package app.lumiere.android.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.PrefNames
import app.lumiere.android.handoff.called
import app.lumiere.android.handoff.standing
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosGroup
import app.lumiere.android.ui.IosRow
import app.lumiere.android.ui.IosSegmented
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import kotlinx.coroutines.delay

/** The iPhone player's sheet: dark, rounded at the top, rising from the foot. A tap outside closes it. */
@Composable
private fun Sheet(title: String, onDone: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onDone)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
        .clickable(remember { MutableInteractionSource() }, null, onClick = onDone), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 520.dp)
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(Palette.surface)
            .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = IosType.headline, color = Color.White, modifier = Modifier.weight(1f))
                Text("Done", style = IosType.headline, color = Palette.accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDone).padding(horizontal = 10.dp, vertical = 6.dp))
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) { content() }
        }
    }
}

/** A grouped list of choices, a tick beside the chosen one. */
@Composable
private fun Choices(header: String, rows: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    if (rows.isEmpty()) return
    Column(Modifier.padding(horizontal = 14.dp)) {
        IosCaption(header, Modifier.padding(start = 6.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Palette.surfaceRaised)) {
            rows.forEachIndexed { i, (label, on) ->
                Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = IosType.body, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (on) Icon(Icons.Default.Check, "Chosen", tint = Palette.accent, modifier = Modifier.size(20.dp))
                }
                if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = 14.dp), 0.5.dp, Color.White.copy(alpha = 0.1f))
            }
        }
    }
}

/** Everything there is to set while a film plays, behind one button: what is heard and read, then how it plays. */
@Composable
internal fun PhoneSettingsSheet(film: Film) {
    var part by rememberSaveable { mutableIntStateOf(0) }
    Sheet("Settings", { film.over = null }) {
        IosSegmented(listOf("Audio & Subtitles", "Playback"), part, { part = it }, Modifier.padding(horizontal = 14.dp))
        if (part == 0) TrackChoices(film) else PlaybackChoices(film)
    }
}

/** The other devices it can go on on. Asked for again as it opens: one may have been turned on since. */
@Composable
internal fun PhoneDevicesSheet(film: Film) {
    LaunchedEffect(film) { while (true) { film.handOn.find(); delay(3_000) } }
    Sheet("Continue On", { film.over = null }) {
        IosGroup(film.handOn.devices.map { to ->
            IosRow(to.called, when (to.kind) { "phone" -> Symbols.phone; "headset" -> Marks.headset; else -> Marks.screen }, note = to.standing) { film.sendTo(to) }
        })
    }
}

@Composable
private fun TrackChoices(film: Film) {
    val audio = film.audio()
    val text = film.subtitles()
    Choices("Audio", audio.map { it.label to it.selected }) { film.chooseAudio(audio[it]) }
    Choices("Subtitles", listOf("Off" to text.none { it.selected }) + text.map { it.label to it.selected }) { film.chooseSubtitles(text.getOrNull(it - 1)) }
    val fetch = listOfNotNull(("Find Subtitles" to film::findSubtitles).takeIf { film.lacksSubtitles }, ("Fix Subtitle Timing" to film::fitSubtitles).takeIf { film.hasSidecars })
    Choices("Subtitles from the Mac", fetch.map { it.first to false }) { film.over = null; fetch[it].second() }
}

@Composable
private fun PlaybackChoices(film: Film) {
    val prefs = film.state.settings
    Segments("Speed", SPEEDS.map(::speedName), SPEEDS.indexOf(film.speed)) { film.speed = SPEEDS[it] }
    Segments("Picture", listOf("Fit", "Fill"), if (prefs.fillsScreen) 1 else 0) { prefs.fillsScreen = it == 1 }
    // A row's width holds single letters, not the sizes' names.
    Segments("Subtitle Size", listOf("S", "M", "L", "XL"), prefs.subtitleSize) { prefs.subtitleSize = it }
    Segments("Subtitle Look", PrefNames.LOOKS, prefs.subtitleStyle) { prefs.subtitleStyle = it }
    Segments("Dialogue Boost", PrefNames.BOOSTS.map { PrefNames.value("dialogueBoost", it) }, PrefNames.BOOSTS.indexOf(prefs.dialogueBoost)) { prefs.dialogueBoost = PrefNames.BOOSTS[it] }
    Segments("Night Sound", listOf("Off", "On"), if (prefs.nightSound) 1 else 0) { prefs.nightSound = it == 1 }
    val choices = SleepTimer.CHOICES
    Segments("Sleep Timer", choices.map { when (it) { 0 -> "Off"; SleepTimer.EPISODE -> "Episode"; else -> "$it min" } }, choices.indexOf(SleepTimer.chosen)) {
        SleepTimer.set(choices[it])
    }
}

@Composable
private fun Segments(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 14.dp)) {
        IosCaption(title, Modifier.padding(start = 6.dp, bottom = 6.dp))
        IosSegmented(options, selected.coerceAtLeast(0), onPick)
    }
}
