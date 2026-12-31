package app.lumiere.android.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Updater
import app.lumiere.android.ui.LField
import app.lumiere.android.ui.LSwitch
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.holdsRemote
import app.lumiere.android.ui.ignoreHeldOk
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.pillTint
import app.lumiere.android.ui.takesTaps
import app.lumiere.android.ui.wayIn
import kotlinx.coroutines.delay

private val PANEL = RoundedCornerShape(28.dp)

/** Settings on a TV or in the headset: the sections at the left, and what the one the remote is on holds at the right. */
@Composable
fun TvSettings(state: AppState) {
    val sections = remember(state) { sections(state.settings) { state } }
    var at by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf<Opt.Pick?>(null) }
    val here = remember { FocusRequester() }
    val first = remember(at, search) { WayIn() }
    StartOn(here)
    LaunchedEffect(Unit) { state.server?.let { if (!Updater.busy) Updater.check(it) } }
    LaunchedEffect(picking) { if (picking == null) OnPage.back() }

    Row(Modifier.fillMaxSize().pageGround().padding(40.dp), Arrangement.spacedBy(32.dp)) {
        SectionList(sections, at.takeIf { search.isBlank() }, here, search, { search = it; picking = null }) { at = it; search = ""; picking = null }
        Box(Modifier.fillMaxSize().clip(PANEL).background(Palette.surface.copy(alpha = 0.45f)).padding(16.dp)) {
            var opened by remember { mutableStateOf(emptySet<Int>()) }
            val (shown, more) = if (search.isBlank()) sections[at].split(at in opened, state.settings) else sections.find(search) to 0
            val list = rememberSaveable(at, search, saver = LazyListState.Saver) { LazyListState() }
            // The first that can be pressed: some only say something.
            val lands = shown.indexOfFirst { it !is Opt.Custom }
            key(at, search) {
                // Out of sight under the choices, and still there, so the remote has its row to come back to.
                LazyColumn(Modifier.graphicsLayer { alpha = if (picking == null) 1f else 0f }.entered(first), list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(shown, { _, o -> o.title }) { i, o -> OptionRow(o, if (i == lands) Modifier.wayIn(first) else Modifier) { picking = it } }
                    if (more > 0) item("more") { TvPill({ opened = opened + at }, Modifier.fillMaxWidth()) { Text("Show $more more", style = MaterialTheme.typography.titleMedium) } }
                }
            }
            if (shown.isEmpty()) Text("No setting has that in its name.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            picking?.let { Choices(state, it) { picking = null } }
        }
    }
}

/** [at]: the section shown, where the remote comes back in. None while searching: then it comes back to the search. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SectionList(sections: List<Section>, at: Int?, here: FocusRequester, search: String, look: (String) -> Unit, choose: (Int) -> Unit) {
    val field = remember { FocusRequester() }
    Column(Modifier.width(280.dp).fillMaxHeight().clip(PANEL).background(Palette.surface.copy(alpha = if (Flavor.quest) 0.55f else 0.82f)).padding(12.dp)
        .verticalScroll(rememberScrollState()).focusProperties { enter = { if (at == null) field else here } }.focusGroup(), Arrangement.spacedBy(4.dp)) {
        Text("Settings", Modifier.padding(start = 18.dp, top = 10.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        sections.forEachIndexed { i, section ->
            TvPill({ choose(i) }, Modifier.fillMaxWidth().then(if (i == at) Modifier.focusRequester(here) else Modifier)
                .onFocusChanged { if (it.isFocused && at != i) choose(i) }, selected = i == at) {
                Icon(section.icon, null, Modifier.size(22.dp))
                Text(section.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        }
        LField(search, look, Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(field), hint = "Search settings")
    }
}

@Composable
private fun OptionRow(o: Opt, modifier: Modifier, open: (Opt.Pick) -> Unit) {
    // It has controls of its own, so it is a box round them and not a thing to press. Nor a focus group: the list, come back
    // to, would put the remote on the box.
    if (o is Opt.Custom) {
        Column(modifier.fillMaxWidth().background(Palette.surfaceRaised, RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text(o.title, style = MaterialTheme.typography.titleMedium)
            if (o.note.isNotEmpty()) Text(o.note, style = MaterialTheme.typography.labelMedium)
            Box(Modifier.padding(top = 8.dp)) { o.draw() }
        }
        return
    }
    val (title, note) = o.shown()
    TvPill({ when (o) { is Opt.Toggle -> o.turn(); is Opt.Pick -> open(o); is Opt.Action -> o.run(); is Opt.Custom -> Unit } },
        modifier.fillMaxWidth(), selected = true, shape = RoundedCornerShape(18.dp), focusedScale = 1.01f) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.65f))
        }
        when (o) {
            is Opt.Toggle -> LSwitch(o.on)
            is Opt.Pick -> Text(o.said, style = MaterialTheme.typography.titleMedium, color = pillTint(Palette.accent))
            else -> Mark(Symbols.chevronRight, tint = pillTint(Palette.textMuted))
        }
    }
}

/** The choices of one setting, over the rest. OK takes the one the remote is on, and Back leaves it as it was. */
@Composable
private fun Choices(state: AppState, o: Opt.Pick, done: () -> Unit) {
    val now = remember(o) { o.now }
    var over by remember(o) { mutableIntStateOf(now) }
    val first = remember { FocusRequester() }
    val list = rememberLazyListState((now - 3).coerceAtLeast(0))
    BackHandler(onBack = done)
    LaunchedEffect(o) { delay(60); runCatching { first.requestFocus() } }
    // The OK that opened this is still held down, and is not for the first thing in it.
    Column(Modifier.fillMaxSize().takesTaps().holdsRemote().ignoreHeldOk(), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A hand has no Back button.
            if (Flavor.quest) TvPill(done) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(22.dp)) }
            Text(o.title, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
        }
        o.sample?.let { Shown(state, it, o.key, over) }
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(o.labels()) { i, label ->
                TvPill({ o.choose(i); done() }, Modifier.fillMaxWidth().then(if (i == now) Modifier.focusRequester(first) else Modifier)
                    .onFocusChanged { if (it.isFocused) over = i }, selected = i == now) {
                    Box(Modifier.width(30.dp)) { if (i == now) Mark(Symbols.check, size = 18.dp) }
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
