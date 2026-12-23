@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package app.lumiere.android.downloads

import android.os.StatFs
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Tint
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.sizeInWords

/** The space Lumiere takes on the phone, what is still coming, then the films and each show's episodes. A tap plays one, a swipe left deletes it. */
@Composable
fun PhoneDownloads(state: AppState) {
    val arrivals = arrivalsOf(state.downloads)
    val shown = state.shownDownloads()
    val (coming, saved) = shown.partition { arrivals?.get(it.id)?.saved == false }
    val films = saved.filter { !it.item.isEpisode }
    val shows = saved.filter { it.item.isEpisode }.groupBy { it.item.heading }
    val list = rememberLazyListState()

    @Composable
    fun Line(download: Download, wide: Boolean, named: Boolean = true) =
        Swipe({ state.letGo(download) }) { DownloadRow(state, download, arrivals?.get(download.id), wide, named) }

    Box(Modifier.fillMaxSize().background(Palette.canvas)) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 96.dp)) {
            item { IosLargeTitle("Downloaded") }
            item { Storage(state) }
            if (shown.isEmpty()) item { Empty() }
            if (coming.isNotEmpty()) item { Header("Downloading") }
            items(coming, key = { it.id }) { Line(it, wide = true) }
            if (films.isNotEmpty()) item { Header("Movies") }
            items(films, key = { it.id }) { Line(it, wide = false) }
            shows.forEach { (show, episodes) ->
                item(key = "show $show") { Header(show, "${counted(episodes.size, "episode")} · ${sizeInWords(episodes.sumOf { it.file.length() })}") }
                items(episodes, key = { it.id }) { Line(it, wide = true, named = false) }
            }
        }
        IosCollapsedTitle(list, "Downloaded")
    }
}

/** The phone's storage as a bar: Lumiere's part, everything else, and what is free. */
@Composable
private fun Storage(state: AppState) {
    val context = LocalContext.current
    val disk = remember { runCatching { StatFs((context.getExternalFilesDir(null) ?: context.filesDir).path) }.getOrNull() }
    val total = disk?.totalBytes ?: 0L
    val free = disk?.availableBytes ?: 0L
    val ours = state.downloads.usedBytes()
    val cap = state.settings.downloadCapGb
    fun share(bytes: Long, least: Float) = (bytes.toFloat() / total).coerceAtLeast(least)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface).padding(14.dp),
        Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Phone Storage", Modifier.weight(1f), style = IosType.headline, color = Palette.textPrimary)
            if (total > 0) Text("${sizeInWords(total - free)} of ${sizeInWords(total)} used", style = IosType.footnote, color = Palette.textSecondary)
        }
        if (total > 0) Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp)).background(Palette.surfaceRaised)) {
            Box(Modifier.weight(share(ours, 0.006f)).fillMaxHeight().background(Palette.accent))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.surface))
            Box(Modifier.weight(share(total - free - ours, 0.001f)).fillMaxHeight().background(Tint.grey))
            Box(Modifier.weight(share(free, 0.001f)).fillMaxHeight())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(Palette.accent, "Lumiere ${sizeInWords(ours)}")
            Legend(Tint.grey, "Other")
            Legend(Palette.surfaceRaised, "Free ${sizeInWords(free)}")
        }
        if (cap > 0) Text("Downloads may use up to $cap GB. Settings can change that.", style = IosType.footnote, color = Palette.textSecondary)
    }
}

@Composable
private fun Legend(colour: Color, words: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(colour))
        Text(words, style = IosType.footnote, color = Palette.textSecondary)
    }
}

@Composable
private fun Header(title: String, under: String? = null) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 6.dp)) {
        Text(title, style = IosType.title, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        under?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary) }
    }
}

@Composable
private fun Empty() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 60.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Default.Download, null, Modifier.size(54.dp), tint = Palette.textMuted)
        Text("No Downloads", style = IosType.title, color = Palette.textPrimary)
        Text("Download films and episodes from their pages. They then play without the Mac.", style = IosType.body, color = Palette.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Swipe(delete: () -> Unit, content: @Composable () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { to -> (to == SwipeToDismissBoxValue.EndToStart).also { if (it) delete() } })
    SwipeToDismissBox(swipe, enableDismissFromStartToEnd = false, backgroundContent = {
        Row(Modifier.fillMaxSize().background(Palette.danger).padding(end = 22.dp), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) {
            Icon(Icons.Default.Delete, null, tint = Color.White)
            Text("Delete", style = IosType.headline, color = Color.White)
        }
    }) { Box(Modifier.background(Palette.canvas)) { content() } }
}

/** [named]: it says which show it is of, which the rows under a show's own heading don't. */
@Composable
private fun DownloadRow(state: AppState, download: Download, arrival: Arrival?, wide: Boolean, named: Boolean) {
    val item = lastLeft(state, download)
    val told = state.settings.unspoiled(item)
    val shape = if (wide) CardShape.Wide else CardShape.Poster
    val picture = if (wide) 112.dp else 58.dp
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { state.actionsFor = item }) { if (arrival?.saved == true) state.push(Screen.Player(download.id, null)) }
        .padding(start = 16.dp)) {
        Row(Modifier.padding(vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.width(picture).aspectRatio(shape.ratio).clip(RoundedCornerShape(7.dp)).background(Palette.surfaceRaised), Alignment.Center) {
                Cover(state.server?.let { imageFor(item, it, shape, 300) }, null, Modifier.matchParentSize(), hidden = wide && state.settings.hides(item))
                CardMarks(item)
                if (arrival?.stage == Arrival.Stage.Coming) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
                    CircularProgressIndicator({ arrival.share }, Modifier.size(30.dp), Color.White, 3.dp, Color.White.copy(alpha = 0.25f))
                }
            }
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                if (item.isEpisode) IosCaption(listOfNotNull(item.episodeLabel, item.seriesName.takeIf { named }).joinToString(" · "))
                Text(told.name.ifEmpty { item.episodeLabel.orEmpty() }, style = IosType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(howItIs(item, download, arrival), style = IosType.footnote, color = if (arrival?.stage == Arrival.Stage.Failed) Palette.danger else Palette.textSecondary)
            }
        }
        HorizontalDivider(Modifier.padding(start = picture + 12.dp, end = 16.dp), 0.5.dp, Palette.border)
    }
}
