package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.cache.childrenOrSaved
import app.lumiere.android.is3D
import app.lumiere.android.player.PlayQueue
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.NothingHere
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.SteeredGrid
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.byNumber
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.kept
import kotlinx.coroutines.launch

/** Folders of subtitles hold nothing to browse: their files are offered with the video. */
private val SUBTITLES = setOf("subs", "subtitles", "sub")

/**
 * A library kept as folders on disk, such as 3D or My Videos: the path across the top as pills to step back along, then
 * the folders, then this one's videos, each playing at once. Back climbs a level.
 */
@Composable
fun TvFolderBrowser(state: AppState, view: Item) {
    val server = state.server ?: return
    val path = kept("path ${view.id}") { mutableStateListOf(view.id to view.name) }
    var byDate by kept("by date ${view.id}") { mutableStateOf(false) }
    // The folder just climbed out of, for the remote to land on.
    var left by remember { mutableStateOf<String?>(null) }
    fun climbTo(depth: Int) { left = path.getOrNull(depth)?.first; while (path.size > depth) path.removeAt(path.lastIndex) }
    BackHandler(path.size > 1) { climbTo(path.size - 1) }

    val here = path.last().first
    val inside = answer("in $here") {
        state.visible(state.childrenOrSaved(here)).filter { !(it.isFolder && it.name.lowercase() in SUBTITLES) }
    }
    val entries = remember(inside.value, byDate) { inside.value?.let { inOrder(it, byDate) } }
    val grid = key(here) { rememberLazyGridState() }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        // A number or a letter typed on the remote jumps to the first entry that starts with it.
        val typed = e.nativeKeyEvent.unicodeChar.toChar()
        if (e.nativeKeyEvent.action != KeyEvent.ACTION_DOWN || !typed.isLetterOrDigit()) return@onPreviewKeyEvent false
        val at = entries.orEmpty().indexOfFirst { it.name.startsWith(typed, ignoreCase = true) }
        if (at >= 0) scope.launch { grid.scrollToItem(at) }
        at >= 0
    }) {
        Row(Modifier.padding(start = TvSpace.margin, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TvPill({ byDate = !byDate }, selected = true) {
                Mark(Symbols.sort)
                Spacer(Modifier.width(6.dp))
                Text(if (byDate) "Newest" else "A–Z")
            }
            val videos = entries.orEmpty().filter { it.isPlayable }
            if (videos.isNotEmpty()) TvPill({ PlayQueue.items = videos; state.push(Screen.Player(videos.first().id, 0.0)) }) {
                Mark(Symbols.play)
                Spacer(Modifier.width(8.dp))
                Text("Play All (${videos.size})")
            }
            // At the top the page's own title says where this is.
            if (path.size > 1) Spacer(Modifier.width(12.dp))
            if (path.size > 1) path.forEachIndexed { i, (_, name) ->
                if (i > 0) Mark(Symbols.chevronRight, size = 14.dp, tint = Palette.textMuted)
                TvPill({ climbTo(i + 1) }, selected = i == path.lastIndex) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        val problem = inside.problem
        when {
            problem != null -> Unanswered(problem, again = inside::again)
            entries == null -> Unit
            entries.isEmpty() -> NothingHere("This folder is empty.")
            else -> SteeredPage {
                Entries(state, server, entries, grid, here, left) { path += it.id to it.name }
            }
        }
    }
}

/** Folders first, then the videos: by name, or the newest first. */
internal fun inOrder(entries: List<Item>, byDate: Boolean): List<Item> = entries.sortedWith(
    if (byDate) compareBy<Item> { !it.isFolder }.thenByDescending { it.dateCreated.orEmpty() }
    else compareBy({ !it.isFolder }, { byNumber(it.name) }))

/** Four across, each new line settling at the top. */
@Composable
private fun Entries(state: AppState, server: Server, entries: List<Item>, grid: LazyGridState, here: String, left: String?, enter: (Item) -> Unit) {
    var at by remember(here) { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    val start = entries.indexOfFirst { it.id == left }.coerceAtLeast(0)
    StartOn(first, here)
    SteeredGrid(grid, at, landing = 0.02f)
    LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), grid,
        contentPadding = PaddingValues(start = TvSpace.margin, end = TvSpace.margin, top = 10.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap), verticalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
        itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
            Column(Modifier.onFocusChanged { if (it.hasFocus) at = i }.then(if (i == start) Modifier.focusRequester(first) else Modifier)) {
                Picture(state, server, e) { if (e.isFolder) enter(e) else state.push(Screen.Player(e.id, null)) }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (e.isFolder) Icon(Icons.Default.Folder, null, tint = Palette.textSecondary, modifier = Modifier.padding(end = 4.dp).size(14.dp))
                    Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                }
                e.childCount?.takeIf { e.isFolder }?.let { Text(counted(it, "item"), style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
private fun Picture(state: AppState, server: Server, e: Item, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusCard({}, onClick) { state.actionsFor = e }.background(Palette.surface),
        contentAlignment = Alignment.Center) {
        val picture = imageFor(e, server, CardShape.Wide, 480)
        Cover(picture, e.name, Modifier.matchParentSize(), hidden = state.settings.hides(e))
        if (!e.isFolder) CardMarks(e, "3D".takeIf { state.is3D(e) })
        else if (picture == null) Icon(Icons.Default.Folder, null, tint = Palette.textSecondary, modifier = Modifier.size(56.dp))
    }
}
