package app.lumiere.android.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.addToCollection
import app.lumiere.android.api.addToPlaylist
import app.lumiere.android.api.applyArtwork
import app.lumiere.android.api.collections
import app.lumiere.android.api.deleteFile
import app.lumiere.android.api.hideFromContinueWatching
import app.lumiere.android.api.identifyApply
import app.lumiere.android.api.inWords
import app.lumiere.android.api.newCollection
import app.lumiere.android.api.newPlaylist
import app.lumiere.android.api.playlists
import app.lumiere.android.api.refreshMetadata
import app.lumiere.android.api.removeArtwork
import app.lumiere.android.api.removeFromLibrary
import app.lumiere.android.api.tryTo
import app.lumiere.android.api.useFrameFromFile
import app.lumiere.android.downloads.letGo
import app.lumiere.android.downloads.save
import app.lumiere.android.list
import app.lumiere.android.mark
import app.lumiere.android.notInterested
import app.lumiere.android.player.upTo
import app.lumiere.android.star
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.MenuEntry
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.frosted
import app.lumiere.android.ui.holdsRemote
import app.lumiere.android.ui.ignoreHeldOk
import app.lumiere.android.ui.imageFor
import kotlinx.coroutines.launch

/** What the card shows: its actions, or a list or a question one of them opened. */
private sealed interface Page {
    data object Menu : Page
    data object Playlist : Page
    data object Collection : Page
    data object Identify : Page
    data object Artwork : Page
    data class Confirm(val question: String, val detail: String, val button: String, val done: String, val run: suspend () -> Unit) : Page
}

/** A card's actions, all that the Mac's right-click menu offers: the title at the left, and beside it what can be done, in groups. */
@Composable
fun TvActions(state: AppState) {
    val item = state.actionsFor ?: return
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    var page by remember(item.id) { mutableStateOf<Page>(Page.Menu) }
    var note by remember(item.id) { mutableStateOf<String?>(null) }
    fun open() = state.actionsFor?.id == item.id
    fun close() { if (open()) state.actionsFor = null }

    /** [work] says what it did in a notice. It goes on when Back closes the card; what went wrong is said on the card while that is up. */
    fun act(work: suspend () -> Unit) {
        note = "Working…"
        state.scope.launch {
            tryTo { work() }.onSuccess { state.changes++; close() }.onFailure {
                // Part of what was refused may have been done: a title found, its pictures not.
                if (it is ServerError) state.changes++
                if (open()) note = it.inWords() else Notice.failed(it.inWords())
            }
        }
    }
    BackHandler { if (page != Page.Menu) page = Page.Menu else close() }

    Box(Modifier.fillMaxSize().ignoreHeldOk().background(Palette.overPage), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Title(item, server)
            Column(Modifier.holdsRemote().heightIn(max = 620.dp).width(400.dp).frosted(20).padding(vertical = 10.dp, horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                note?.let { Text(it, color = Palette.accent, style = MaterialTheme.typography.labelMedium) }
                when (val p = page) {
                    Page.Menu -> Menu(listOf(
                        going(state, item, ::close),
                        keeping(state, item, server, userId, ::act) { page = it },
                        describing(state, item, server, ::act, ::close) { page = it },
                        removing(item, server) { page = it },
                    ))
                    Page.Playlist -> Picker(state, "Add to Playlist", newLabel = "New Playlist", load = { server.playlists(userId) },
                        onPick = { to -> act { server.addToPlaylist(to.id, listOf(item.id)); Notice.show("Added to ${to.name}") } },
                        onNew = { name -> act { server.newPlaylist(name, listOf(item.id), userId, state.roomOpen); Notice.show("Added to $name") } })
                    Page.Collection -> Picker(state, "Add to Collection", newLabel = "New Collection", load = { server.collections(userId) },
                        onPick = { to -> act { server.addToCollection(to.id, listOf(item.id)); Notice.show("Added to ${to.name}") } },
                        onNew = { name -> act { server.newCollection(name, listOf(item.id), state.roomOpen); Notice.show("Added to $name") } })
                    Page.Identify -> Identify(server, item) { c -> act { server.identifyApply(item.id, c); Notice.show("Identified as ${c.name}") } }
                    Page.Artwork -> ArtworkPicker(server, item,
                        onPick = { type, a -> act { server.applyArtwork(item.id, type, a.url); Notice.show("Artwork changed") } },
                        onRemove = { type -> act { server.removeArtwork(item.id, type); Notice.show("Artwork removed") } })
                    is Page.Confirm -> Confirm(p.question, p.detail, p.button, onNo = { page = Page.Menu }) { act { p.run(); Notice.show(p.done) } }
                }
            }
        }
    }
}

@Composable
private fun Title(item: Item, server: Server) {
    Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Cover(imageFor(item, server, CardShape.Poster, 360), null, large = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).shadow(24.dp, RoundedCornerShape(14.dp))
                .background(Palette.surfaceRaised, RoundedCornerShape(14.dp)))
        Text(item.heading, style = MaterialTheme.typography.titleMedium, maxLines = 2)
        item.episodeLine?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Palette.textSecondary, maxLines = 2) }
        item.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.textSecondary, maxLines = 3,
            overflow = TextOverflow.Ellipsis) }
    }
}

/** Playing it, and the pages it leads to. */
private fun going(state: AppState, item: Item, close: () -> Unit): List<MenuEntry> = buildList {
    fun go(label: String, icon: ImageVector, to: Screen) { add(MenuEntry(label, icon) { close(); state.push(to) }) }
    if (item.isPlayable || item.isSeries) go(if (item.positionTicks > 0) "Resume" else "Play", Icons.Default.PlayArrow, Screen.Player(item.id, null))
    if (item.isPlayable && item.positionTicks > 0) go("Play from Beginning", Icons.Default.Replay, Screen.Player(item.id, 0.0))
    go("Details", Icons.Default.Info, Screen.Detail(item.id))
    if (item.isEpisode && item.seriesId != null) go("Go to ${item.seriesName ?: "Show"}", Icons.Default.Tv, Screen.Detail(item.seriesId))
    if (item.isEpisode && item.seasonId != null) go("Go to Season", Icons.AutoMirrored.Filled.List, Screen.Detail(item.seasonId))
}

/** Where it stands with the person watching: watched, favourite, and the lists it is on. */
private fun keeping(state: AppState, item: Item, server: Server, userId: String, act: (suspend () -> Unit) -> Unit,
                    open: (Page) -> Unit): List<MenuEntry> = buildList {
    val settings = state.settings
    val watched = item.played
    add(MenuEntry(if (watched) "Mark as Unwatched" else "Mark as Watched",
        if (watched) Icons.Outlined.RemoveCircleOutline else Icons.Default.CheckCircle) {
        act { state.mark(listOf(item), !watched) }
    })
    if (item.isEpisode && item.seriesId != null) add(MenuEntry("Mark as Watched up to Here", Icons.Default.DoneAll) {
        act {
            val unwatched = server.episodes(userId, item.seriesId, null).upTo(item).filter { !it.played }
            state.mark(unwatched, true, "Marked ${counted(unwatched.size, "episode")} as Watched")
        }
    })
    add(MenuEntry(if (item.favorite) "Remove from Favourites" else "Add to Favourites", if (item.favorite) Icons.Default.StarBorder else Icons.Default.Star) {
        act { state.star(item, !item.favorite) }
    })
    if (!state.roomOpen && (item.isPlayable || item.isSeries) && item.positionTicks == 0L) {
        val queued = item.id in settings.watchlist
        add(MenuEntry(if (queued) "Remove from Up Next" else "Add to Up Next", if (queued) Icons.Default.Check else Icons.Default.Add) {
            act { state.list(item, !queued) }
        })
    }
    add(MenuEntry("Not Interested", Icons.Outlined.Block) {
        act { state.notInterested(item) }
    })
    if (item.positionTicks > 0) add(MenuEntry("Hide from Up Next", Icons.Default.VisibilityOff) {
        act { server.hideFromContinueWatching(item.id); Notice.show("Hidden from Up Next") }
    })
    add(MenuEntry("Add to Playlist…", Icons.AutoMirrored.Filled.PlaylistAdd) { open(Page.Playlist) })
    if (item.type != "BoxSet") add(MenuEntry("Add to Collection…", Icons.Default.LibraryAdd) { open(Page.Collection) })
    else {
        val pinned = item.id in settings.pinnedCollections
        add(MenuEntry(if (pinned) "Remove from Home" else "Show on Home", Icons.Default.Home) {
            act {
                settings.pinnedCollections = if (pinned) settings.pinnedCollections - item.id else settings.pinnedCollections + item.id
                Notice.show(if (pinned) "Removed from Home" else "On Home, in a row of its own")
            }
        })
    }
    if (item.isPlayable) state.downloads.find(item.id).let { saved ->
        add(if (saved == null) MenuEntry("Download", Icons.Default.Download) { act { state.save(item) } }
            else MenuEntry("Remove Download", Icons.Default.Delete) { act { state.letGo(saved) } })
    }
    if (item.isSeries) add(MenuEntry("Keep Episodes Ready…", Icons.Default.Download) { act { state.push(Screen.SavedShow(item)) } })
}

/** Its details and pictures. */
private fun describing(state: AppState, item: Item, server: Server, act: (suspend () -> Unit) -> Unit, close: () -> Unit,
                       open: (Page) -> Unit): List<MenuEntry> = buildList {
    add(MenuEntry("Edit Details…", Icons.Default.Edit) { close(); state.push(Screen.Edit(item.id)) })
    if (item.type in setOf("Movie", "Series")) add(MenuEntry("Identify…", Icons.Default.Search) { open(Page.Identify) })
    add(MenuEntry("Refresh Metadata", Icons.Default.Refresh) {
        act { server.refreshMetadata(item.id, false); Notice.show("Refreshed") }
    })
    add(MenuEntry("Replace Metadata and Artwork…", Icons.Default.Autorenew) {
        open(Page.Confirm("Replace metadata and artwork?", "It is looked up again. Titles, synopses and posters are replaced, including your own edits. Locked fields are kept.", "Replace",
            "Replaced") { server.refreshMetadata(item.id, true) })
    })
    add(MenuEntry("Choose or Remove Artwork…", Icons.Default.Image) { open(Page.Artwork) })
    if (item.isPlayable) add(MenuEntry("Use Frame from File as Picture", Icons.Default.PhotoCamera) {
        act { server.useFrameFromFile(item.id); Notice.show("The picture is now a frame from the file") }
    })
}

/** Taking it away, each after a question. */
private fun removing(item: Item, server: Server, open: (Page) -> Unit): List<MenuEntry> = buildList {
    if (item.type == "BoxSet") add(MenuEntry("Delete Collection…", Icons.Default.Delete, red = true) {
        open(Page.Confirm("Delete this collection?", "Its films and shows stay in the library.", "Delete", "Deleted") { server.removeFromLibrary(item.id) })
    })
    else add(MenuEntry("Remove from Library…", Icons.Outlined.RemoveCircleOutline, red = true) {
        open(Page.Confirm("Remove from the library?", "The file stays on the disk. Restore it from Removed Items on the Mac.", "Remove", "Removed") {
            server.removeFromLibrary(item.id) })
    })
    if (item.isPlayable) add(MenuEntry("Delete File…", Icons.Default.Delete, red = true) {
        open(Page.Confirm("Move the file to the Trash?", "It leaves the library and goes to the Mac's Trash.", "Move to Trash", "Moved to the Trash") {
            server.deleteFile(item.id) })
    })
}

@Composable
private fun Menu(groups: List<List<MenuEntry>>) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        groups.forEachIndexed { g, entries ->
            if (g > 0) item { Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp).background(Color.Black.copy(alpha = 0.22f))) }
            itemsIndexed(entries, key = { _, e -> e.label }) { i, e ->
                TvPill(e.run, Modifier.fillMaxWidth().then(if (g == 0 && i == 0) Modifier.focusRequester(first) else Modifier),
                    tint = if (e.red) Palette.danger else Palette.textPrimary, shape = RoundedCornerShape(12.dp)) {
                    Text(e.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(e.icon, null, Modifier.size(20.dp))
                }
            }
        }
    }
}
