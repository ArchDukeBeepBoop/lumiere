@file:OptIn(ExperimentalComposeUiApi::class)

package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.SavedSearch
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.byIds
import app.lumiere.android.open
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Finder
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.SteeredList
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.rememberFinder

private const val SPACE = "␣"
private const val BACK = "⌫"
private const val CLEAR = "Clear"
private val KEYS = "abcdefghijklmnopqrstuvwxyz1234567890".map(Char::toString) + listOf(SPACE, BACK, CLEAR)

/** Search with a remote: one line of letters to sweep along, and what is found below, filling in with every press. */
@Composable
fun TvSearchScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val finder = rememberFinder(state)
    // The phone's keyboard types here while this page is open.
    DisposableEffect(finder) {
        RemoteHost.typing = { finder.term = it }
        onDispose { RemoteHost.typing = null }
    }
    // Before anything is typed. Nothing in the private room, where what is opened is not kept.
    val opened = answer("opened") { if (state.roomOpen) emptyList() else state.wanted(server.byIds(userId, state.settings.recentlyOpened)) }.value.orEmpty()
    val best = finder.titles.firstOrNull().takeUnless { finder.idle }
    val kinds = if (finder.idle) listOf("Recently Viewed" to opened) else listOf(
        "Movies" to finder.titles.filter { it.type == "Movie" },
        "Shows" to finder.titles.filter { it.isSeries },
        "More" to finder.titles.filter { it.type != "Movie" && !it.isSeries && !it.isEpisode },
        "Episodes" to finder.titles.filter { it.isEpisode },
    )
    val first = remember { FocusRequester() }
    StartOn(first)
    val list = rememberLazyListState()
    var at by remember { mutableStateOf<Int?>(null) }
    // Each part of the page comes to its top: the letters leave the whole of it to what was found.
    SteeredList(list, at, landing = 0f)
    fun Modifier.isAt(part: Int) = onFocusChanged { if (it.hasFocus) at = part }
    SteeredPage {
        LazyColumn(Modifier.fillMaxSize().pageGround(), list, PaddingValues(bottom = 240.dp)) {
            item("words") { Column(Modifier.padding(top = 28.dp).isAt(0), Arrangement.spacedBy(12.dp)) { Words(state, finder, first) } }
            if (best != null) item("best") { Column(inLine.padding(top = 16.dp).isAt(1)) { Best(best, server) { state.open(best) } } }
            kinds.filter { it.second.isNotEmpty() }.forEachIndexed { i, (kind, titles) ->
                item(kind) { Box(Modifier.isAt(i + if (best != null) 2 else 1)) { TitleRow(kind, titles, server) { state.open(it) } } }
            }
        }
    }
}

/** What is typed, the letters to type it with, and what it may mean. */
@Composable
private fun Words(state: AppState, finder: Finder, first: FocusRequester) {
    Text(finder.term.ifEmpty { "Search" }, inLine, style = TvType.title.copy(fontSize = 30.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (finder.term.isEmpty()) Palette.textMuted else Palette.textPrimary)
    Letters(finder.term, { finder.term = it }, first)
    Kept(finder) { state.push(Screen.SavedSearch(it)) }
    Hints(finder)
    if (finder.people.isNotEmpty()) Row(inLine, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        finder.people.take(4).forEach { person -> LButton(primary = false, onClick = { state.open(person) }) { Text(person.name) } }
    }
    finder.problem?.let { Unanswered(it, again = finder::again) }
    if (finder.nothing) Text("Nothing by that name.", inLine, style = MaterialTheme.typography.bodyMedium)
}

/** The page's margin. Its rows pass it as they turn, so each line keeps to it by itself. */
private val inLine = Modifier.padding(horizontal = TvSpace.margin)

/** One line of letters to sweep along, typing [term]. */
@Composable
internal fun Letters(term: String, onTerm: (String) -> Unit, first: FocusRequester) {
    LazyRow(Modifier.entered(), contentPadding = PaddingValues(TvSpace.margin, 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(KEYS) { key ->
            // The letter under the remote swells; the words beside them would push the line about.
            TvPill({
                onTerm(when (key) { SPACE -> "$term "; BACK -> term.dropLast(1); CLEAR -> ""; else -> term + key })
            }, if (key == KEYS.first()) Modifier.focusRequester(first) else Modifier, focusedScale = if (key.length == 1) 1.35f else 1.1f) {
                Text(if (key == CLEAR) key else key.uppercase(), fontSize = 18.sp)
            }
        }
    }
}

/** The searches kept, before anything is typed, and then the way to keep this one. */
@Composable
private fun Kept(finder: Finder, open: (String) -> Unit) {
    @Composable fun Pill(words: String, press: () -> Unit) = TvPill(press, selected = true) {
        Mark(Marks.bookmark, size = 18.dp)
        Text(words, Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (finder.idle && finder.kept.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = TvSpace.margin), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(finder.kept, { it.words }) { saved -> Pill(saved.words) { open(saved.words) } }
    }
    // It stays where it is once pressed, so that the remote does.
    if (finder.keepable) Box(inLine) { Pill(if (finder.isKept) "Saved" else "Save Results") { if (!finder.isKept) finder.keep() } }
}

/** Whole names to jump to, or what was searched for before. */
@Composable
private fun Hints(finder: Finder) {
    val hints = if (finder.idle) finder.earlier else (finder.people + finder.titles).map { it.heading }.distinct()
    if (hints.isNotEmpty()) Row(inLine, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        hints.take(5).forEach { hint -> TvPill({ finder.term = hint }, selected = true) { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }
}

/** The best match, large. */
@Composable
private fun Best(title: Item, server: Server, onClick: () -> Unit) {
    val menu = LocalCardMenu.current
    Text("Top Result", style = TvType.row)
    Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        Box(Modifier.width(300.dp).aspectRatio(CardShape.Wide.ratio).focusCard({}, onClick, onMenu = menu?.let { { it(title) } }).background(Palette.surface)) {
            Cover(imageFor(title, server, CardShape.Wide, 1000), title.name, Modifier.matchParentSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title.heading, style = TvType.title, maxLines = 2)
            Text(listOfNotNull(title.kind, title.year?.toString(), title.episodeLabel).joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = Palette.textSecondary)
        }
    }
}
