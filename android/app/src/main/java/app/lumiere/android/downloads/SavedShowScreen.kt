@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.lumiere.android.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.IosCircle
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.LTextButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.cardPicture
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.sizeInWords

/** One show on this device: how many of its next episodes are always here, and those that are. */
@Composable
fun SavedShowScreen(state: AppState, show: Item) {
    val tv = LocalFormFactor.current.isTv
    val shelf = downloadShelf(state)
    val episodes = shelf.all.filter { it.item.isEpisode && it.item.seriesId == show.id }
    val (here, coming) = episodes.partition { it.saved }
    val count = KeptShows.of(state.app).count(show.id)
    val first = remember { FocusRequester() }
    StartOn(first)
    DownloadsPage(show.name, trailing = {
        if (tv) LTextButton({ state.push(Screen.Detail(show.id)) }) { Text("All Episodes") }
        else IosCircle(Symbols.info, "The show's page", { state.push(Screen.Detail(show.id)) }, size = 38)
    }) {
        if (here.isNotEmpty()) item { Said(ShowHere(show.id, here).let { "${it.line} · ${sizeInWords(it.bytes)}" }) }
        item { Heading("Keep Ready") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KeptShows.COUNTS.forEach { n ->
                    Box(if (n == count) Modifier.focusRequester(first) else Modifier) { LChip(n == count, { if (n != count) state.keep(show, n) }) { Text(if (n == 0) "Off" else "Next $n") } }
                }
            }
        }
        item { Said(if (count == 0) "Choose how many, and the next ones come by themselves." else "The next $count are always here, also while Lumiere is closed. They go once you've watched them.") }
        if (coming.isNotEmpty()) item("coming") { Box(Modifier.padding(top = 10.dp)) { OnItsWayCard(state, OnItsWay(coming, here.filter { it.id in state.downloads.together })) } }
        if (here.isNotEmpty()) item("episodes") { Heading("Episodes") }
        items(here, key = { it.id }) { one -> if (tv) Line(state, one) else Swipe({ state.letGo(one.download) }) { Episode(state, one, Modifier.fillMaxWidth()) } }
    }
}

/** An episode as the remote goes over it, with its Remove beside it. */
@Composable
private fun Line(state: AppState, one: Here) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val focus = LocalFocusManager.current
    Episode(state, one, Modifier.weight(1f))
    // The remote goes on to the next line before this one leaves from under it.
    LTextButton({ focus.moveFocus(FocusDirection.Down) || focus.moveFocus(FocusDirection.Up); state.letGo(one.download) }) { Text("Remove") }
}

@Composable
private fun Episode(state: AppState, one: Here, modifier: Modifier) {
    val told = state.settings.unspoiled(one.item)
    Row(modifier.focusCard({}, { state.push(Screen.Player(one.id, null)) }, onMenu = { state.actionsFor = one.item }).padding(6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(if (LocalFormFactor.current.isTv) 160.dp else 112.dp).aspectRatio(CardShape.Wide.ratio).clip(RoundedCornerShape(7.dp)).background(Palette.surfaceRaised)) {
            Cover(state.server?.let { cardPicture(one.item, it, CardShape.Wide, LocalFormFactor.current) }, null, Modifier.matchParentSize(), hidden = state.settings.hides(one.item))
            CardMarks(one.item)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(told.name.ifEmpty { one.item.episodeLabel.orEmpty() }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(one.item.episodeLabel.takeIf { told.name.isNotEmpty() }, howItIs(one)).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Palette.textSecondary)
        }
    }
}

@Composable
private fun Swipe(delete: () -> Unit, content: @Composable () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { to -> (to == SwipeToDismissBoxValue.EndToStart).also { if (it) delete() } })
    SwipeToDismissBox(swipe, enableDismissFromStartToEnd = false, backgroundContent = {
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Palette.danger).padding(end = 22.dp), Arrangement.End, Alignment.CenterVertically) {
            Text("Remove", style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
    }) { Box(Modifier.background(Palette.canvas)) { content() } }
}
