package app.lumiere.android.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.ui.Chosen
import app.lumiere.android.ui.FrameCard
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosSectionHeader
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.PhoneRow
import app.lumiere.android.ui.ShelfSizes
import app.lumiere.android.ui.cards.CardName
import app.lumiere.android.ui.cards.GoingOn
import app.lumiere.android.ui.cards.GoingOnCard
import app.lumiere.android.ui.cards.StyledCard
import app.lumiere.android.ui.iosClick
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.shelves
import app.lumiere.android.ui.sizeInWords
import app.lumiere.android.ui.upNextLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the phone has with it: what to go on with, the shows and films as their libraries' own cards, and what is on its way. */
@Composable
fun PhoneDownloads(state: AppState) {
    val shelf = downloadShelf(state)
    val list = rememberLazyListState()
    val across = LocalConfiguration.current.screenWidthDp.let { if (it < 600) 2 else it / 260 }

    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 96.dp)) {
            item { IosLargeTitle("Downloaded") }
            if (shelf.saved.isNotEmpty()) item { Text(shelf.about, Modifier.padding(horizontal = 16.dp), style = IosType.footnote, color = Palette.textSecondary) }
            item { Doors(state) }
            if (shelf.coming.isNotEmpty()) item("coming") { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { OnItsWayCard(state, OnItsWay(shelf.coming, shelf.saved.filter { it.id in state.downloads.together })) } }
            if (shelf.all.isEmpty()) item { Column(Modifier.padding(horizontal = 16.dp)) { NothingYet(state) } }
            if (shelf.goingOn.isNotEmpty()) item("going on") { GoingOnRow(state, shelf.goingOn) }
            cards("Shows", shelf.shows, across, { it.id }) { show, width -> SavedCard(state, show.show, show.line, width) { state.push(Screen.SavedShow(show.show)) } }
            cards("Films", shelf.films.filter { it.item.type != "Video" }, across, { it.id }) { film, width -> SavedCard(state, film.item, howItIs(film), width) { state.push(Screen.Player(film.id, null)) } }
            cards("Videos", shelf.films.filter { it.item.type == "Video" }, across, { it.id }) { video, width -> state.server?.let { FrameCard(video.item, it, Modifier.width(width)) { state.push(Screen.Player(video.id, null)) } } }
        }
        IosCollapsedTitle(list, "Downloaded")
    }
}

/** What to do about it all: fill it, or empty it. */
@Composable
private fun Doors(state: AppState) {
    val count = state.downloads.all.size
    val free by produceState("", count) { value = withContext(Dispatchers.IO) { "${sizeInWords(state.downloads.room(state.settings.downloadCapGb))} to fill" } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
        Door("Pack for a Trip", "Enough for the way", Marks.suitcase, Modifier.weight(1f)) { state.push(Screen.Trip) }
        Door("Make Room", free.ifEmpty { " " }, Marks.gap, Modifier.weight(1f)) { state.push(Screen.MakeRoom) }
    }
}

@Composable
private fun Door(name: String, line: String, mark: ImageVector, modifier: Modifier, open: () -> Unit) =
    Row(modifier.height(66.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface).iosClick(open), verticalAlignment = Alignment.CenterVertically) {
        Icon(mark, null, Modifier.padding(start = 12.dp).size(26.dp), Palette.textPrimary)
        Column(Modifier.padding(horizontal = 10.dp)) {
            Text(name, style = IosType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

@Composable
private fun GoingOnRow(state: AppState, titles: List<Item>) {
    val server = state.server ?: return
    val look = state.shelves.progress
    val screen = LocalConfiguration.current.screenWidthDp.dp
    val height = remember(titles, look, screen) { ShelfSizes(tv = false, screen).goingOn(titles.map { GoingOn.of(it, look) }.toSet()) }
    PhoneRow("Continue Watching") {
        items(titles, key = { it.id }) { item ->
            Chosen(Modifier.width(GoingOn.of(item, look).width(height))) { names ->
                GoingOnCard(item, look, server, height) { state.push(Screen.Player(item.id, null)) }
                CardName(if (names) item.heading else "", if (names) upNextLine(item) else item.timeLeft.orEmpty())
            }
        }
    }
}

/** [things] in rows of [across], each as wide as its share of the page. */
private fun <T> LazyListScope.cards(title: String, things: List<T>, across: Int, id: (T) -> String, card: @Composable (T, Dp) -> Unit) {
    if (things.isEmpty()) return
    item(title) { Spacer(Modifier.height(20.dp)); IosSectionHeader(title); Spacer(Modifier.height(6.dp)) }
    items(things.chunked(across), key = { "$title ${id(it.first())}" }) { row ->
        val width = (LocalConfiguration.current.screenWidthDp.dp - 32.dp - 14.dp * (across - 1)) / across
        Row(Modifier.padding(horizontal = 16.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp)) { row.forEach { Box(Modifier.width(width)) { card(it, width) } } }
    }
}

/** The card its library gives it with nothing written on it: at half a page wide that couldn't be read, so it stands under it. */
@Composable
private fun SavedCard(state: AppState, item: Item, line: String, width: Dp, open: () -> Unit) {
    val server = state.server ?: return
    Chosen(Modifier.width(width)) { names ->
        StyledCard(item, state.shelves.cardOf(item), server, width, blank = true, onClick = open)
        CardName(if (names) item.heading else "", line)
    }
}
