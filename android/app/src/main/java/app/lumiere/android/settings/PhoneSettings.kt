package app.lumiere.android.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosChip
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.LSwitch
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.iosClick

/** Settings on a phone: every section down one page. */
@Composable
fun PhoneSettings(state: AppState) {
    val list = rememberLazyListState()
    val sections = remember(state) { sections(state.settings) { state } }
    Box(Modifier.fillMaxSize().background(Palette.ground)) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
            item { IosLargeTitle("Settings", 0.dp) }
            sections.forEach { section ->
                item(section.name) { IosCaption(section.name, Modifier.padding(top = 28.dp, bottom = 4.dp)) }
                items(section.options, { "${section.name} ${it.title}" }) { Option(it) }
            }
        }
        IosCollapsedTitle(list, "Settings")
    }
}

@Composable
private fun Option(o: Opt) {
    Column(Modifier.fillMaxWidth()) {
        when (o) {
            is Opt.Toggle -> Line(o, Modifier.iosClick(o::turn)) { LSwitch(o.on) }
            is Opt.Action -> Line(o, Modifier.iosClick(o.run)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), Palette.textMuted) }
            is Opt.Pick -> {
                Line(o)
                LazyRow(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(o.labels()) { i, label -> IosChip(i == o.now, label) { o.choose(i) } }
                }
            }
            is Opt.Custom -> if (o.folds) Folded(o) else { Line(o); Box(Modifier.padding(bottom = 10.dp)) { o.draw() } }
        }
        HorizontalDivider(thickness = 0.5.dp, color = Palette.border)
    }
}

/** Shut until it is asked for. */
@Composable
private fun Folded(o: Opt.Custom) {
    var open by rememberSaveable { mutableStateOf(false) }
    Line(o, Modifier.iosClick { open = !open }) {
        Icon(if (open) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, if (open) "Close" else "Open", Modifier.size(22.dp), Palette.textMuted)
    }
    if (open) Box(Modifier.padding(bottom = 12.dp)) { o.draw() }
}

@Composable
private fun Line(o: Opt, press: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    val (title, note) = o.words()
    Row(Modifier.fillMaxWidth().then(press).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = IosType.body, color = Palette.textPrimary)
            if (note.isNotEmpty()) Text(note, style = IosType.footnote, color = Palette.textSecondary)
        }
        end()
    }
}
