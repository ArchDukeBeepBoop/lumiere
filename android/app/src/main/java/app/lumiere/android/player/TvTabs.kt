package app.lumiere.android.player

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.api.pictureSize
import app.lumiere.android.ui.Badge
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.holdsRemote
import app.lumiere.android.ui.ignoreHeldOk
import app.lumiere.android.ui.imageFor
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** How tall the tabs are. The transport rises by as much while they show. */
internal val TabsHeight = 196.dp

/** A row of theirs runs to the picture's edges. */
private val inRow = PaddingValues(horizontal = TvSpace.margin, vertical = 6.dp)

/** Under the TV's transport: Info, Chapters where the file has them, and Episodes. A tab is chosen by moving onto it; Up or Back returns to the bar. */
@Composable
internal fun TvTabs(film: Film, opened: String) {
    val item = film.item ?: return
    val tabs = listOfNotNull("Info", "Chapters".takeIf { item.chapters.isNotEmpty() }, "Episodes".takeIf { item.isEpisode })
    var tab by remember { mutableStateOf(opened.takeIf { it in tabs } ?: tabs.first()) }
    val first = remember { FocusRequester() }
    fun close() { film.over = null }
    LaunchedEffect(Unit) { delay(40); runCatching { first.requestFocus() } }
    BackHandler(onBack = ::close)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Column(Modifier.holdsRemote().ignoreHeldOk().fillMaxWidth().height(TabsHeight)
            .background(Color.Black.copy(alpha = 0.88f)).padding(top = 8.dp)) {
            val landing = remember { tab }
            Row(Modifier.padding(horizontal = 52.dp).onPreviewKeyEvent { e ->
                val up = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                up.also { if (it) close() }
            }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tabs.forEach { t ->
                    TvPill({ tab = t }, (if (t == landing) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) tab = t }, selected = t == tab) {
                        Text(t, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            when (tab) {
                "Info" -> InfoTab(film, item)
                "Chapters" -> ChaptersTab(film, item)
                "Episodes" -> SeasonRow(film, 176.dp, inRow)
            }
        }
    }
}

@Composable
private fun InfoTab(film: Film, item: Item) {
    Row(Modifier.padding(horizontal = TvSpace.margin), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        AsyncImage(imageFor(item, film.server, CardShape.Poster, 220), null, contentScale = ContentScale.Crop,
            modifier = Modifier.width(88.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Palette.surface))
        Column(Modifier.widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(item.episodeLine ?: item.name, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(listOfNotNull(item.year?.toString(), item.length).joinToString(" · "), style = TextStyle(fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f)))
                badges(film, item).forEach { Badge(it) }
            }
            item.overview?.let { Text(it, style = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, color = Color.White.copy(alpha = 0.85f)), maxLines = 3, overflow = TextOverflow.Ellipsis) }
            if (item.people.isNotEmpty()) Text("With " + item.people.take(5).joinToString(", ") { it.name },
                style = TextStyle(fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.6f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What the picture and sound are as they play here, not as the file says. */
@OptIn(UnstableApi::class)
private fun badges(film: Film, item: Item): List<String> {
    val video = film.player.videoFormat
    return listOfNotNull(item.officialRating, pictureSize(video?.width, video?.height), hdrName(video),
        when (film.player.audioFormat?.channelCount) { 6 -> "5.1"; 8 -> "7.1"; else -> null }, "CC".takeIf { film.subtitles().isNotEmpty() })
}

@Composable
private fun ChaptersTab(film: Film, item: Item) {
    val here = remember { item.chapters.indexOfLast { it.startSeconds <= film.clock.now() }.coerceAtLeast(0) }
    val list = rememberLazyListState((here - 1).coerceAtLeast(0))
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = inRow) {
        itemsIndexed(item.chapters) { i, c ->
            Box(Modifier.width(176.dp).height(96.dp).focusCard { film.clock.seek(c.startSeconds); film.over = null }
                .clip(RoundedCornerShape(8.dp)).background(Palette.surface)) {
                if (i == here) Tag("Now", Modifier.align(Alignment.TopEnd))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    Text(clock(c.startSeconds), style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White, fontFeatureSettings = "tnum"))
                    Text(c.name?.takeIf { it.isNotBlank() } ?: "Chapter ${i + 1}", style = TextStyle(fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f)),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
