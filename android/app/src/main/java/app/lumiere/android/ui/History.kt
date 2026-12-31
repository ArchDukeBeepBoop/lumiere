package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.history
import app.lumiere.android.forgetWatching
import app.lumiere.android.open
import java.time.LocalDate

/**
 * Everything watched, as a list to look through and to tidy: by day, searched by name, and Choose picks out several to take
 * off it at once. That forgets their place and that they were watched, here and on the Mac. The files stay.
 */
@Composable
fun HistoryScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val tv = LocalFormFactor.current.isTv
    val pages = kept("history ${state.privateLibraries} ${state.roomOpen}") { Pages(100, Item::id, keep = { !state.hides(it.libraryId) }) { start, count -> server.history(userId, start, count) } }
    var kind by kept("kind") { mutableStateOf(HistoryKind.All) }
    var words by kept("words") { mutableStateOf("") }
    // Null unless some are being chosen.
    var chosen by remember(kind, state.roomOpen) { mutableStateOf<Set<String>?>(null) }
    var gone by remember { mutableStateOf(emptySet<String>()) }
    val shown = remember(pages.rows, kind, words, gone) { pages.rows.filter { it.id !in gone && kind.keeps(it) && HistoryDays.finds(it, words) } }
    val days = remember(shown) { HistoryDays.of(shown, LocalDate.now()) }
    val list = rememberLazyListState()
    WhileSeen(pages, pages.asks, kind, words, LocalChanges.current) {
        if (pages.asked > 0) pages.refresh((list.firstVisibleItemIndex - 2).coerceAtLeast(0))
        // By how many are shown: what is searched for may be far down.
        snapshotFlow { pages.asked to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }.collect { (_, last) ->
            val rest = list.layoutInfo.totalItemsCount - last
            if (!pages.ended && pages.problem == null && rest < 30) pages.more()
        }
    }

    fun take(ids: Set<String>) {
        state.question = Question("Remove ${counted(ids.size, "title")} from your history?", "The Mac forgets that you watched them and where you left off. The files stay.", "Remove") {
            chosen = null
            gone = gone + ids
            state.act { state.forgetWatching(pages.rows.filter { it.id in ids }) }
        }
    }

    Column(Modifier.fillMaxSize().pageGround()) {
        if (!tv) IosLargeTitle("History")
        else if (!LocalInTvLibrary.current) Text("History", style = TvType.title, modifier = Modifier.padding(start = TvSpace.margin, top = 28.dp, bottom = 14.dp))
        val side = if (tv) TvSpace.margin else LocalFormFactor.current.gutter
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach)) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = side, end = side, bottom = 96.dp)) {
                item("words") {
                    if (tv) LField(words, { words = it }, Modifier.width(420.dp), hint = "Search history")
                    else IosSearchField(words, { words = it }, "Search History", margin = 0.dp)
                }
                item("kinds") {
                    Row(Modifier.acrossThePage(side).padding(vertical = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = side), Arrangement.spacedBy(10.dp)) {
                        val picked = chosen
                        LChip(picked != null, { chosen = if (picked == null) emptySet() else null }) { Text(if (picked == null) "Choose" else "Done") }
                        if (!picked.isNullOrEmpty()) LChip(false, { take(picked) }) { Text("Remove ${picked.size}") }
                        HistoryKind.entries.forEach { k -> LChip(kind == k, { kind = k }) { Text(k.label) } }
                    }
                }
                for ((day, items) in days) {
                    item("day $day") { Text(day, Modifier.padding(top = 16.dp, bottom = 6.dp), style = if (tv) TvType.row else MaterialTheme.typography.titleMedium) }
                    items(items, key = { it.id }) { item ->
                        val picked = chosen
                        HistoryLine(item, server, picked?.contains(item.id)) {
                            if (picked == null) state.open(item) else chosen = if (item.id in picked) picked - item.id else picked + item.id
                        }
                    }
                }
                item {
                    if (pages.problem != null || pages.rows.isEmpty()) Foot(pages, "Nothing watched yet.")
                    else if (pages.ended && shown.isEmpty()) NothingHere("Nothing matches.")
                }
            }
        }
    }
}

/** One thing watched. [chosen]: null unless some are being chosen. */
@Composable
private fun HistoryLine(item: Item, server: Server, chosen: Boolean?, onClick: () -> Unit) = Chosen(Modifier.fillMaxWidth()) { names ->
    Row(Modifier.fillMaxWidth().focusCard({}, onClick, onMenu = LocalCardMenu.current?.let { menu -> { menu(item) } }).padding(vertical = 6.dp, horizontal = if (LocalFormFactor.current.isTv) 6.dp else 0.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (chosen != null) Icon(if (chosen) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, if (chosen) "Chosen" else "Not chosen",
            Modifier.size(24.dp), tint = if (chosen) Palette.accent else Palette.textSecondary)
        Box(Modifier.width(104.dp).aspectRatio(CardShape.Wide.ratio).clip(RoundedCornerShape(6.dp)).background(Palette.surface)) {
            Cover(imageFor(item, server, CardShape.Wide, 240), null, Modifier.matchParentSize())
            item.progress?.let { WatchedBar(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
        }
        Column(Modifier.weight(1f)) {
            Text(if (names) item.heading else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (names) item.episodeLine ?: item.year?.toString().orEmpty() else "", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(item.timeLeft ?: if (item.played) "Watched" else "", style = MaterialTheme.typography.labelMedium, color = Palette.textSecondary)
    }
}
