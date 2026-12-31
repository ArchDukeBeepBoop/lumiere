package app.lumiere.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Choice
import app.lumiere.android.api.Facet
import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.RunTime
import app.lumiere.android.api.Seen
import kotlinx.coroutines.delay

/** One of the lists a library's filters are chosen from. [pick] is what it asks once the option at that place is chosen, or let go of. */
internal class FilterList(val title: String, val options: List<Option>, val pick: (Int) -> LibraryQuery) {
    class Option(val words: String, val chosen: Boolean, val count: Int? = null)
    /** What is chosen in it, in words. */
    val said: String get() = options.filter { it.chosen }.joinToString(", ") { it.words }
}

private val RATINGS = listOf(9, 8, 7, 6, 5)

/** Every list there is something to choose from in, the order first. */
internal fun LibraryQuery.lists(choices: Map<Facet, List<Choice>>): List<FilterList> = listOf(
    FilterList("Sort", LibraryOrder.entries.map { FilterList.Option(it.label, it == sorted) }) { copy(order = LibraryOrder.entries[it], from = null) },
    FilterList("Watched", Seen.entries.map { FilterList.Option(it.label, it == seen) }) { at -> copy(seen = Seen.entries[at].takeIf { it != seen }) },
    FilterList("Rating", RATINGS.map { FilterList.Option("$it and up", it == rated) }) { at -> copy(rated = RATINGS[at].takeIf { it != rated } ?: 0) },
    FilterList("Length", RunTime.entries.map { FilterList.Option(it.label, it == length) }) { at -> copy(length = RunTime.entries[at].takeIf { it != length }) },
) + Facet.entries.mapNotNull { facet ->
    val chosen = facets[facet].orEmpty()
    // One chosen before stays in its list, so that it can be let go of.
    val known = choices[facet].orEmpty().let { all -> all + (chosen - all.map { it.value }.toSet()).map { Choice(it, 0) } }
    if (known.isEmpty()) null
    else FilterList(facet.title, known.map { FilterList.Option(facet.says(it.value), it.value in chosen, it.count) }) { at -> turned(facet, known[at].value) }
} + FilterList("Only", listOf(FilterList.Option("Favourites", starred), FilterList.Option("Files that are not all there", incomplete))) {
    if (it == 0) copy(starred = !starred) else copy(incomplete = !incomplete)
}

/** Each thing it is narrowed by, in words, with the question less that one. */
internal fun LibraryQuery.chosen(): List<Pair<String, LibraryQuery>> = listOfNotNull(
    seen?.let { it.label to copy(seen = null) }, rated.takeIf { it > 0 }?.let { "Rated $it and up" to copy(rated = 0) }, length?.let { it.label to copy(length = null) },
    if (starred) "Favourites" to copy(starred = false) else null, if (incomplete) "Not all there" to copy(incomplete = false) else null,
) + facets.flatMap { (facet, values) -> values.map { facet.says(it) to turned(facet, it) } }

/** How a library is ordered and what it is narrowed to: the lists, then the one that was opened. What is chosen shows on the page behind at once. */
@Composable
internal fun LibraryFilters(shelf: LibraryShelf, close: () -> Unit) = OverPage {
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shelf) { shelf.readChoices() }
    BackHandler { if (open != null) open = null else close() }
    val lists = shelf.query.lists(shelf.choices.orEmpty())
    val list = lists.firstOrNull { it.title == open }
    Panel(list?.title ?: "Sort and Filter", if (list != null) ({ open = null }) else null, close) {
        key(open) {
            if (list != null) Rows(list.options.map { Line(it.words, it.count?.takeIf { n -> n > 0 }?.toString().orEmpty(), it.chosen) }, list.options.indexOfFirst { it.chosen }) { shelf.ask(list.pick(it)) }
            else Rows(lists.map { Line(it.title, it.said, null) }, 0) { open = lists[it].title }
        }
        shelf.problem?.let { Text(it, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
    }
}

/** [chosen]: ticked or not, or null for one that leads on. */
private class Line(val words: String, val aside: String, val chosen: Boolean?)

@Composable
private fun Panel(title: String, back: (() -> Unit)?, close: () -> Unit, content: @Composable () -> Unit) {
    val tv = LocalFormFactor.current.isTv
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (tv) 0.35f else 0.5f)).clickable(remember { MutableInteractionSource() }, null, enabled = !tv, onClick = close),
        contentAlignment = if (tv) Alignment.CenterEnd else Alignment.BottomCenter) {
        if (tv) Column(Modifier.holdsRemote().padding(end = 36.dp).width(380.dp).heightIn(max = 480.dp).background(Palette.surface, RoundedCornerShape(22.dp)).padding(10.dp)) {
            Text(title, Modifier.padding(start = 14.dp, top = 6.dp, bottom = 8.dp), style = TvType.meta)
            content()
        } else Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(Palette.surface).clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (back != null) Text("Back", Modifier.clickable(onClick = back).padding(vertical = 6.dp), style = IosType.body, color = Palette.accent)
                Text(title, Modifier.weight(1f).padding(horizontal = if (back != null) 12.dp else 0.dp), style = IosType.headline, color = Palette.textPrimary)
                Text("Done", Modifier.clickable(onClick = close).padding(horizontal = 8.dp, vertical = 6.dp), style = IosType.headline, color = Palette.accent)
            }
            content()
        }
    }
}

@Composable
private fun Rows(rows: List<Line>, first: Int, pick: (Int) -> Unit) {
    val tv = LocalFormFactor.current.isTv
    // A row off screen can't take the remote, so the list opens on the one it is to start from.
    val start = first.coerceIn(0, maxOf(0, rows.lastIndex))
    val here = remember { FocusRequester() }
    if (tv) LaunchedEffect(Unit) { delay(60); runCatching { here.requestFocus() } }
    LazyColumn(state = rememberLazyListState(start), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        itemsIndexed(rows) { i, row ->
            if (tv) TvPill({ pick(i) }, Modifier.fillMaxWidth().then(if (i == start) Modifier.focusRequester(here) else Modifier), shape = RoundedCornerShape(12.dp)) {
                Words(row, MaterialTheme.typography.titleMedium)
            } else Row(Modifier.fillMaxWidth().clickable { pick(i) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Words(row, IosType.body) }
        }
    }
}

@Composable
private fun RowScope.Words(line: Line, style: TextStyle) {
    if (line.chosen != null) Box(Modifier.size(28.dp), Alignment.CenterStart) { if (line.chosen) Icon(Icons.Default.Check, "Chosen", Modifier.size(20.dp)) }
    Text(line.words, Modifier.weight(1f), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    // What was chosen in a list, or how many titles an option would leave.
    if (line.aside.isNotEmpty()) Text(line.aside, Modifier.padding(start = 10.dp).widthIn(max = 170.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
