package app.lumiere.android.settings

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
import app.lumiere.android.Screen
import app.lumiere.android.ui.IosChip
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosGroup
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosRow
import app.lumiere.android.ui.IosSearchField
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.LSwitch
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.pageGround

/** Settings on a phone: its sections, each with a page of its own, and a search that answers with the settings themselves. */
@Composable
fun PhoneSettings(state: AppState) {
    val list = rememberLazyListState()
    var search by rememberSaveable { mutableStateOf("") }
    val sections = remember(state) { sections(state.settings) { state } }
    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 40.dp)) {
            item { IosLargeTitle("Settings") }
            item { IosSearchField(search, { search = it }, "Search settings") }
            if (search.isNotBlank()) {
                val found = sections.find(search)
                if (found.isEmpty()) item { Text("No setting has that in its name.", inPage.padding(vertical = 16.dp), style = IosType.footnote, color = Palette.textSecondary) }
                items(found, { "found ${it.title}" }) { Option(it) }
            } else inGroups(sections).forEach { group ->
                item(group.first().name) {
                    IosGroup(group.map { section ->
                        val changed = section.changed(state.settings)
                        IosRow(section.name, section.icon, if (changed > 0) "$changed changed" else null, section.about) { state.push(Screen.SettingsPage(section.name)) }
                    }, Modifier.padding(top = 18.dp))
                }
            }
        }
        IosCollapsedTitle(list, "Settings")
    }
}

/** One section by itself. */
@Composable
internal fun PhoneSettingsPage(state: AppState, name: String) {
    val list = rememberLazyListState()
    var showsAll by rememberSaveable { mutableStateOf(false) }
    val section = remember(state, name) { sections(state.settings) { state }.first { it.name == name } }
    val (shown, more) = section.split(showsAll, state.settings)
    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 40.dp)) {
            item { IosLargeTitle(name) }
            items(shown, { it.title }) { Option(it) }
            if (more > 0) item("more") {
                Text("Show $more more", inPage.iosClick { showsAll = true }.padding(vertical = 12.dp), style = IosType.body, color = Palette.accent)
            }
        }
        IosCollapsedTitle(list, name)
    }
}

private val inPage = Modifier.fillMaxWidth().padding(horizontal = 16.dp)

@Composable
private fun Option(o: Opt) {
    Column(inPage) {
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
    val (title, note) = o.shown()
    Row(Modifier.fillMaxWidth().then(press).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = IosType.body, color = Palette.textPrimary)
            if (note.isNotEmpty()) Text(note, style = IosType.footnote, color = Palette.textSecondary)
        }
        end()
    }
}
