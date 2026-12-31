package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.favourites
import app.lumiere.android.api.howMany
import app.lumiere.android.api.isNew
import app.lumiere.android.api.lastPlayedOn
import app.lumiere.android.api.libraryPage
import app.lumiere.android.api.newestCollections
import app.lumiere.android.api.playlists
import app.lumiere.android.api.tryTo
import app.lumiere.android.api.watchedLately
import app.lumiere.android.downloads.shownDownloads
import app.lumiere.android.enough
import app.lumiere.android.libraries
import app.lumiere.android.pageOf
import app.lumiere.android.remote.RemoteClient
import app.lumiere.android.ui.cards.LibraryStack
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** What a library page says of one library: its [newest], and how [many] are in it, where that is known. */
private class Glance(val newest: List<Item>, val many: Int?)

/** What one of the lists has in it, and the title that pictures it. */
private class ListGlance(val line: String, val picture: Item?)

/**
 * How [count] libraries stand on the page, by their places: the first as wide as the page and the rest in pairs, with one left
 * over at the end wide too. Where more go [across], in even rows.
 */
internal fun arranged(count: Int, across: Int): List<List<Int>> =
    if (across > 2) (0 until count).chunked(across) else listOf(listOf(0)).take(count) + (1 until count).chunked(2)

/** "312 films · 4 new" */
internal fun aboutLibrary(kind: String?, many: Int?, newest: List<Item>): String {
    val one = when (kind) { "movies" -> "film"; "tvshows" -> "show"; "music" -> "album"; else -> "video" }
    // The Mac was asked for so many and no more.
    val new = newest.count { it.isNew }
    return listOfNotNull(many?.let { counted(it, one) }, new.takeIf { it > 0 }?.let { "$it${if (it >= LATEST) "+" else ""} new" }).joinToString(" · ")
}

/** How many of a library's latest the Mac answers with. */
private const val LATEST = 24

/** The phone's Library tab: each library as a stack of what its titles come in, the lists kept across them, and what arrived lately. */
@Composable
fun PhoneLibraryScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    // Left out until it comes: the page is what is above it.
    val lately = answer("recent", state.privateLibraries, state.settings.notInterested) {
        state.enough(18) { server.libraryPage(userId, null, 0, it, "DateCreated", true, types = "Movie,Series") }
    }
    val recent = lately.value.orEmpty()
    val across = phoneColumns()
    val screen = LocalConfiguration.current.screenWidthDp
    val stacks = if (screen < 600) 2 else screen / 260
    val libraries = state.libraries
    val (first, lists) = ledBy(keptLists(state, server, userId), away = lately.missed, state.shownDownloads().size) { it.saved }

    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item { IosLargeTitle("Library") { RemoteButton(state) } }
            if (first != null) item {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp)) { ListTile(first.saying("These play without the Mac"), server, Modifier.weight(1f)) }
            }
            items(arranged(libraries.size, stacks), key = { row -> libraries[row.first()].id }) { row ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), Arrangement.spacedBy(GAP)) {
                    // One alone is as wide as the page, unless there are more columns than libraries.
                    val columns = if (stacks > 2) stacks else row.size
                    val width = (screen.dp - 32.dp - GAP * (columns - 1)) / columns
                    row.forEach { LibraryTile(state, server, userId, libraries[it], width) }
                }
            }
            items(lists.chunked(if (stacks > 2) 3 else 2)) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp)) { row.forEach { ListTile(it, server, Modifier.weight(1f)) } }
            }
            if (recent.isNotEmpty()) {
                item { Spacer(Modifier.height(26.dp)); IosSectionHeader("Recently Added"); Spacer(Modifier.height(10.dp)) }
                items(recent.chunked(across), key = { "recent " + it.first().id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp)) {
                        row.forEach { item -> Box(Modifier.weight(1f)) { ItemCard(item, server, CardShape.Poster, fill = true) { state.push(Screen.Detail(item.id)) } } }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        IosCollapsedTitle(list, "Library")
    }
}

private val GAP = 14.dp

@Composable
private fun RemoteButton(state: AppState) {
    val context = LocalContext.current
    val tv = remember { RemoteClient.lastTv(context)?.removePrefix("Lumiere on ") }
    if (Flavor.isRemote) IosCircle(Marks.remote, "Remote for ${tv ?: "the TV"}", { state.push(Screen.Remote) }, size = 38)
}

/** A library: its stack, its name and what is in it. */
@Composable
private fun LibraryTile(state: AppState, server: Server, userId: String, library: Item, width: Dp) {
    val glance = answer("library ${library.id}", library.id) {
        coroutineScope {
            val music = library.collectionType == "music"
            val many = async { tryTo { server.howMany(userId, library) }.getOrNull() }
            Glance(if (music) server.albums(userId, library.id, 0, LATEST, "DateCreated", descending = true) else server.latest(userId, library.id), many.await())
        }
    }.value
    val line = glance?.let { aboutLibrary(library.collectionType, it.many, it.newest) }.orEmpty()
    Whole(readOut(library.name, line), { state.push(pageOf(library)) }, Modifier.width(width)) {
        Column {
            LibraryStack(library, glance?.newest.orEmpty(), state.settings.cardStyles, server, width)
            Text(library.name, Modifier.padding(top = 9.dp), style = IosType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // A space while it is waited for, so that nothing moves when it comes.
            Text(line.ifEmpty { " " }, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One thing to tap and to be read out as, whatever is drawn in it. */
@Composable
private fun Whole(name: String, open: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) = Box(modifier.pressScale()) {
    Box(Modifier.clearAndSetSemantics {}) { content() }
    Box(Modifier.matchParentSize().semantics { contentDescription = name }.clickable(remember { MutableInteractionSource() }, null, onClick = open))
}

private class KeptList(val name: String, val mark: ImageVector, val glance: ListGlance?, val saved: Boolean = false, val open: () -> Unit) {
    fun saying(line: String) = KeptList(name, mark, ListGlance(line, glance?.picture), saved, open)
}

/** With the Mac [away] and something [saved], the one of [lists] that still plays leads the page. Otherwise all stay in place. */
internal fun <T> ledBy(lists: List<T>, away: Boolean, saved: Int, plays: (T) -> Boolean): Pair<T?, List<T>> =
    if (away && saved > 0) lists.firstOrNull(plays) to lists.filterNot(plays) else null to lists

/** "Films, 312 films", or the name alone while nothing more is known. */
internal fun readOut(name: String, line: String?): String = listOf(name, line.orEmpty()).filter { it.isNotBlank() }.joinToString(", ")

/** The lists kept across the libraries. Each is asked for more than it shows: some of it may be the other room's. */
@Composable
private fun keptLists(state: AppState, server: Server, userId: String): List<KeptList> {
    @Composable fun glance(name: String, load: suspend () -> ListGlance): ListGlance? = answer(name, state.privateLibraries) { load() }.value
    val starred = glance("starred") { listed(state.enough(MOST) { server.favourites(userId, 0, it, "Movie,Series,BoxSet,MusicAlbum", "DateCreated", descending = true) }, "title") }
    val watched = glance("watched") {
        val last = state.enough(1) { server.watchedLately(userId, it) }.firstOrNull()
        ListGlance(last?.lastPlayedOn(ZoneId.systemDefault())?.let { CuratorNote.whenWas(it, LocalDate.now()).replaceFirstChar(Char::uppercase) } ?: "Nothing yet", last)
    }
    val sets = glance("sets") { listed(state.enough(MOST) { server.newestCollections(userId, it) }, "collection") }
    val orders = glance("orders") { listed(state.visible(server.playlists(userId)), "playlist") }
    val downloads = state.shownDownloads().size
    return listOf(
        KeptList("Favourites", Symbols.starOutline, starred) { state.push(Screen.Favourites) },
        KeptList("History", Marks.stub, watched) { state.push(Screen.History) },
        KeptList("Collections", Marks.boxSet, sets) { state.push(Screen.Collections) },
        KeptList("Playlists", Marks.runningOrder, orders) { state.push(Screen.Playlists) },
        KeptList("Downloaded", Symbols.download, ListGlance(if (downloads > 0) counted(downloads, "title") else "Nothing yet", null), saved = true) { state.push(Screen.Downloads) },
        KeptList(ON_DEVICE, Symbols.phone, ListGlance("Its own files", null)) { state.push(Screen.OnThisPhone) },
    )
}

/** The most of a list that is counted. */
private const val MOST = 100

private fun listed(all: List<Item>, one: String) =
    ListGlance(if (all.isEmpty()) "Nothing yet" else if (all.size >= MOST) "$MOST+ ${one}s" else counted(all.size, one), all.firstOrNull { it.primaryTag != null || it.isEpisode })

@Composable
private fun ListTile(list: KeptList, server: Server, modifier: Modifier) = Whole(readOut(list.name, list.glance?.line), list.open, modifier) {
    Row(Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface), verticalAlignment = Alignment.CenterVertically) {
        Icon(list.mark, null, Modifier.padding(start = 12.dp).size(26.dp), Palette.textPrimary)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(list.name, style = IosType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(list.glance?.line ?: " ", style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        list.glance?.picture?.let { Cover(cardPicture(it, server, CardShape.Poster, LocalFormFactor.current), null, Modifier.width(44.dp).fillMaxHeight()) }
    }
}
