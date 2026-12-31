package app.lumiere.android.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.enough
import app.lumiere.android.tv.CardRow
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Chosen
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LTextButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.LocalInTvLibrary
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.ShelfSizes
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.answer
import app.lumiere.android.ui.cardPicture
import app.lumiere.android.ui.cards.CardName
import app.lumiere.android.ui.cards.GoingOn
import app.lumiere.android.ui.cards.GoingOnCard
import app.lumiere.android.ui.cards.StyledCard
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.shelves
import app.lumiere.android.ui.sizeInWords
import app.lumiere.android.ui.upNextLine
import app.lumiere.android.ui.wayIn

/** What is saved on this device and what is still coming. */
@Composable
fun DownloadsScreen(state: AppState) {
    if (!LocalFormFactor.current.isTv) return PhoneDownloads(state)
    val server = state.server ?: return
    val shelf = downloadShelf(state)
    val first = remember { FocusRequester() }
    StartOn(first)
    val screen = LocalConfiguration.current.screenWidthDp.dp
    val side = Modifier.padding(horizontal = TvSpace.margin)
    val inLibrary = LocalInTvLibrary.current
    LazyColumn(Modifier.fillMaxSize().pageGround(), contentPadding = PaddingValues(top = if (inLibrary) 8.dp else 28.dp, bottom = 96.dp)) {
        if (!inLibrary) item { Text("Downloaded", side, style = TvType.title) }
        item {
            Row(side.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                LButton({ state.push(Screen.Trip) }, Modifier.focusRequester(first), primary = shelf.all.isEmpty()) { Text("Pack for a Trip") }
                if (shelf.saved.isNotEmpty()) {
                    LButton({ state.push(Screen.MakeRoom) }, primary = false) { Text("Make Room") }
                    Said(shelf.about)
                }
            }
        }
        if (shelf.coming.isNotEmpty()) item("coming") { Box(side.padding(vertical = 8.dp)) { OnItsWayCard(state, OnItsWay(shelf.coming, shelf.saved.filter { it.id in state.downloads.together })) } }
        if (shelf.all.isEmpty()) item { Column(side) { NothingYet(state) } }
        if (shelf.goingOn.isNotEmpty()) item("going on") { GoingOnRow(state, server, shelf.goingOn, ShelfSizes(tv = true, screen)) }
        for ((title, titles) in listOf("Shows" to shelf.shows.map { it.show to it.line }, "Films" to shelf.films.map { it.item to howItIs(it) }))
            if (titles.isNotEmpty()) item(title) {
                CardRow(title) { first ->
                    itemsIndexed(titles, key = { _, one -> one.first.id }) { i, (item, line) ->
                        Box(if (i == 0) Modifier.wayIn(first) else Modifier) {
                            StyledCard(item, state.shelves.cardOf(item), server, ShelfSizes(tv = true, screen).card, news = line) { state.push(if (item.isSeries) Screen.SavedShow(item) else Screen.Player(item.id, null)) }
                        }
                    }
                }
            }
    }
}

@Composable
private fun GoingOnRow(state: AppState, server: Server, titles: List<Item>, sizes: ShelfSizes) {
    val look = state.shelves.progress
    val height = remember(titles, look, sizes) { sizes.goingOn(titles.map { GoingOn.of(it, look) }.toSet()) }
    CardRow("Continue Watching") { first ->
        itemsIndexed(titles, key = { _, item -> item.id }) { i, item ->
            Box(if (i == 0) Modifier.wayIn(first) else Modifier) {
                Chosen(Modifier.width(GoingOn.of(item, look).width(height))) { names ->
                    GoingOnCard(item, look, server, height) { state.push(Screen.Player(item.id, null)) }
                    CardName(if (names) item.heading else "", if (names) upNextLine(item) else item.timeLeft.orEmpty())
                }
            }
        }
    }
}

/** Nothing saved: what it is for, and the shows under way that could be kept here from now on. */
@Composable
internal fun NothingYet(state: AppState) {
    val userId = state.session?.userId ?: return
    val next = answer("ready", state.roomOpen, state.privateLibraries) { state.enough(3) { state.server?.nextUp(userId, null, it).orEmpty() } }.value.orEmpty()
    Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Said("Nothing is here yet. What you download plays without the Mac: on a plane, on the road, or while it is asleep.")
        val shows = next.filter { it.seriesId != null }.distinctBy { it.seriesId }.take(3)
        if (shows.isNotEmpty()) Heading("Keep a Show Ready")
        shows.forEach { Ready(state, it) }
    }
}

@Composable
private fun Ready(state: AppState, next: Item) = Chosen(Modifier) { names ->
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(state.server?.let { cardPicture(next, it, CardShape.Poster, LocalFormFactor.current) }, null, Modifier.width(44.dp).aspectRatio(CardShape.Poster.ratio))
        Column(Modifier.weight(1f)) {
            Text(if (names) next.heading else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Next is ${next.episodeLabel}", style = MaterialTheme.typography.labelMedium, color = Palette.textSecondary)
        }
        LTextButton({ state.keep(Item(id = next.seriesId!!, name = next.heading, type = "Series", libraryId = next.libraryId), 3) }) { Text("Keep Next 3") }
    }
}

/** "1 hr 12 min left · 2.1 GB" */
internal fun howItIs(one: Here): String = listOfNotNull(if (one.item.played) "Watched" else one.item.timeLeft ?: one.item.length, sizeInWords(one.bytes)).joinToString(" · ")
