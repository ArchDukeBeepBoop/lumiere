package app.lumiere.android.health

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Server
import app.lumiere.android.api.slowPost
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pageGround
import org.json.JSONArray
import org.json.JSONObject

/** Library Health, as on the Mac: what is wrong in a sentence, what Lumiere can mend, and a page for each kind. */
@Composable
fun HealthScreen(state: AppState) {
    val server = state.server ?: return
    val report = answer("health", state.roomOpen) { server.health(state.roomOpen) }
    val all = report.value
    HealthPage("Library Health", if (all == null) null else HealthPlan.verdict(all)) {
        if (all == null) return@HealthPage item { report.problem?.let { Unanswered(it) { report.again() } } ?: Said("Checking the library…") }
        val steps = HealthPlan.steps(all)
        if (steps.isNotEmpty()) {
            item { Heading("What Lumiere can do") }
            items(steps, { it.first.name }) { (mend, count) -> Repair(state, server, mend, count) }
        }
        HealthKind.Group.entries.forEach { group ->
            val found = HealthPlan.found(all, group)
            if (found.isNotEmpty()) {
                item(group.name) { Heading(group.title) }
                items(found, { it.kind.id }) { f -> Kind(f) { state.push(Screen.HealthOf(f.kind.id)) } }
            }
        }
        val well = HealthPlan.well(all)
        if (well.isNotEmpty()) item { Heading("Nothing found"); Said(well.joinToString(", ") { it.kind.title.replaceFirstChar(Char::lowercase) }.replaceFirstChar(Char::uppercase) + ".") }
    }
}

/** Everything found of one kind. */
@Composable
fun HealthKindScreen(state: AppState, id: String) {
    val server = state.server ?: return
    val kind = HealthKind.named(id)
    val report = answer("health $id", state.roomOpen) { server.health(state.roomOpen, id) }
    // The Mac answers for the room it is asked about. This device's own list is gone by as well.
    val found = report.value?.firstOrNull()?.samples?.filter { it.library == null || !state.hides(it.library) }
    HealthPage(kind.title, listOfNotNull(kind.meaning, kind.onMac).joinToString(" ")) {
        when {
            found == null -> item { report.problem?.let { Unanswered(it) { report.again() } } ?: Said("Looking…") }
            found.isEmpty() -> item { Said("None any more.") }
            else -> items(found, { "${it.id} ${it.name}" }) { one -> Sample(one, open = { state.push(Screen.Detail(one.id)) }) { state.ignore(kind, one) { report.again() } } }
        }
    }
}

@Composable
private fun HealthPage(title: String, under: String?, content: LazyListScope.() -> Unit) {
    val tv = LocalFormFactor.current.isTv
    val side = if (tv) TvSpace.margin else 16.dp
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().pageGround(), list, contentPadding = PaddingValues(start = side, end = side, top = if (tv) 28.dp else 0.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { if (tv) Text(title, style = TvType.title) else IosLargeTitle(title, 0.dp) }
        if (under != null) item { Said(under) }
        content()
    }
    if (!tv) IosCollapsedTitle(list, title)
}

@Composable
private fun Heading(words: String) = Text(words, Modifier.padding(top = 18.dp, bottom = 2.dp), style = MaterialTheme.typography.titleLarge)

@Composable
private fun Said(words: String) = Text(words, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Repair(state: AppState, server: Server, mend: Mend, count: Int) {
    var working by remember { mutableStateOf(false) }
    Card {
        Words("${mend.job} ($count)", mend.says, Modifier.weight(1f))
        LButton({ working = true; state.act { try { state.mend(server, mend) } finally { working = false } } }, primary = false, enabled = !working) { Text(if (working) "Working…" else "Mend") }
    }
}

@Composable
private fun Kind(f: Finding, open: () -> Unit) = Card(Modifier.focusCard(open)) {
    Words(f.kind.title, listOfNotNull(f.kind.meaning, f.change?.plus(".")).joinToString(" "), Modifier.weight(1f))
    Text("${f.count}", style = MaterialTheme.typography.titleLarge)
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), Palette.textMuted)
}

@Composable
private fun Sample(one: Finding.Sample, open: () -> Unit, ignore: () -> Unit) = Card {
    Words(one.title, one.detail.orEmpty(), Modifier.weight(1f).focusCard(open).padding(6.dp))
    LButton(ignore, primary = false) { Text("Ignore") }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().background(Palette.surface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)

@Composable
private fun Words(title: String, note: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
}

private fun AppState.ignore(kind: HealthKind, one: Finding.Sample, again: () -> Unit) = act {
    val mac = server ?: return@act
    mac.ignoreHealth(kind.id, listOf(one.id), on = true)
    again()
    Notice.show("${one.title} ignored") { act { mac.ignoreHealth(kind.id, listOf(one.id), on = false); again() } }
}

/** Runs one repair on the Mac and says what came of it, with a way back where there is one. */
private suspend fun AppState.mend(mac: Server, mend: Mend) {
    fun done(words: String, undo: (suspend () -> Unit)? = null) {
        changes++
        Notice.show(words, undo = undo?.let { back -> { act { back(); changes++ } } })
    }
    when (mend) {
        Mend.MoveToSeasons -> {
            val ids = mac.health(roomOpen, "MisfiledEpisodes").firstOrNull()?.samples.orEmpty().map { it.id }
            val moved = JSONObject(mac.slowPost("Library/Health/MoveMisfiled", body = JSONObject().put("Ids", JSONArray(ids))))
            val move = moved.optInt("Move")
            if (move <= 0) return done("They were already where they belong")
            mac.post("Library/Refresh")
            done("${counted(moved.optInt("Episodes"), "episode")} moved") { mac.post("Library/Health/UndoMove", JSONObject().put("Move", move)); mac.post("Library/Refresh") }
        }
        Mend.FileTitles -> {
            val renamed = JSONObject(mac.slowPost("Library/Health/FileTitles")).optInt("Renamed")
            if (renamed == 0) done("None of these filenames holds a title") else done("${counted(renamed, "episode")} named") { mac.post("Library/Health/FileTitles/Undo") }
        }
        Mend.FillCollections -> { mac.slowPost("Lumiere/Collections/Fill"); done("Collections filled") }
        Mend.TakeFrames -> { mac.post("Metadata/Frames"); done("The Mac is taking the frames") }
        Mend.ReadFolders -> { mac.post("Library/Refresh"); done("The Mac is reading the folders") }
    }
}
