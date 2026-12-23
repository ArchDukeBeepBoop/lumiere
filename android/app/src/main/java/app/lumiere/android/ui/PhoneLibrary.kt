package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.libraryPage
import app.lumiere.android.downloads.shownDownloads
import app.lumiere.android.enough
import app.lumiere.android.isAnime
import app.lumiere.android.libraries
import app.lumiere.android.pageOf
import app.lumiere.android.remote.RemoteClient

/** The phone's Library tab: the libraries, the lists kept across them, the remote and Settings, then what arrived lately. */
@Composable
fun PhoneLibraryScreen(state: AppState) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val context = LocalContext.current
    // Left out until it comes: the page is the list above it.
    val recent = answer("recent", state.privateLibraries, state.settings.notInterested) {
        state.enough(18) { server.libraryPage(userId, null, 0, it, "DateCreated", true, types = "Movie,Series") }
    }.value.orEmpty()
    val downloads = state.shownDownloads().size
    val across = phoneColumns()

    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().background(Palette.canvas)) {
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            IosLargeTitle("Library") {
                IosAvatar(state.session?.userName ?: "") { state.guarded { state.push(Screen.Settings) } }
            }
        }
        item {
            IosGroup(state.libraries.map { v ->
                val (icon, tile) = libraryLook(v)
                IosRow(v.name, icon, tile) { state.push(pageOf(v)) }
            }, Modifier.padding(top = 8.dp))
        }
        item {
            IosGroup(listOf(
                IosRow("Favourites", Icons.Default.Star, Tint.orange) { state.push(Screen.Favourites) },
                IosRow("Collections", Icons.Default.CollectionsBookmark, Tint.teal) { state.push(Screen.Collections) },
                IosRow("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, Tint.indigo) { state.push(Screen.Playlists) },
                IosRow(ON_DEVICE, Icons.Default.PhoneAndroid, Tint.sky) { state.push(Screen.OnThisPhone) },
                IosRow("Downloaded", Icons.Default.Download, Tint.green, value = downloads.takeIf { it > 0 }?.toString()) {
                    state.push(Screen.Downloads)
                },
            ), Modifier.padding(top = 22.dp))
        }
        item {
            IosGroup(listOfNotNull(
                if (Flavor.isRemote) IosRow("TV Remote", Icons.Default.SettingsRemote, Tint.slate,
                    value = RemoteClient.lastTv(context)?.removePrefix("Lumiere on ")) { state.push(Screen.Remote) } else null,
                IosRow("Settings", Icons.Default.Settings, Tint.grey) { state.guarded { state.push(Screen.Settings) } },
            ), Modifier.padding(top = 22.dp))
        }
        if (recent.isNotEmpty()) {
            item { Spacer(Modifier.height(26.dp)); IosSectionHeader("Recently Added") ; Spacer(Modifier.height(10.dp)) }
            recent.chunked(across).forEachIndexed { i, row ->
                item(key = "recent-$i") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { item ->
                            Box(Modifier.weight(1f)) { ItemCard(item, server, CardShape.Poster, fill = true) { state.push(Screen.Detail(item.id)) } }
                        }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    IosCollapsedTitle(list, "Library")
    }
}

/** A library's icon and tile colour, by what it holds. */
private fun libraryLook(view: Item) = when {
    view.isAnime -> Icons.Default.Animation to Tint.orange
    view.collectionType == "movies" -> Icons.Default.Movie to Tint.blue
    view.collectionType == "tvshows" -> Icons.Default.Tv to Tint.purple
    view.collectionType == "music" -> Icons.Default.MusicNote to Tint.pink
    else -> Icons.Default.Folder to Tint.sky
}
