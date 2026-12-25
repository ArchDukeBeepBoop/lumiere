@file:OptIn(ExperimentalFoundationApi::class)

package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardPicture
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.LocalPlace
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TitlePage
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WatchedBar
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.episodeCaption
import app.lumiere.android.ui.opensAt
import app.lumiere.android.ui.wayIn
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A show's seasons, with what can be done with the chosen one at the end of them. */
@Composable
internal fun Seasons(page: TitlePage) {
    val open = remember { WayIn() }
    val row = rememberLazyListState()
    val chosen = page.seasons.indexOfFirst { it.id == page.season?.id }
    // A long show's chosen season may stand past the edge.
    LaunchedEffect(chosen) { if (chosen >= 0 && row.layoutInfo.visibleItemsInfo.none { it.index == chosen }) row.scrollToItem((chosen - 1).coerceAtLeast(0)) }
    Box(Modifier.padding(start = TvSpace.margin, end = TvSpace.margin, top = 8.dp, bottom = 4.dp)) {
        LazyRow(Modifier.entered(open).clip(RoundedCornerShape(50)).background(Palette.surface.copy(alpha = 0.72f)).padding(5.dp), row,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(page.seasons, key = { it.id }) { season -> SeasonPill(season, season.id == page.season?.id, open) { page.season = season } }
            if (page.seasons.size > 2) item("order") { TvPill(page::turnOrder, selected = page.newestFirst) { Text("Newest First") } }
            item("unwatched") { TvPill({ page.onlyUnwatched = !page.onlyUnwatched }, selected = page.onlyUnwatched) { Text("Unwatched") } }
            item("mark") {
                val watched = page.episodes.isNotEmpty() && page.episodes.all { it.played }
                TvPill({ page.markSeason(!watched) }) { Text(if (watched) "Mark Season Unwatched" else "Mark Season Watched") }
            }
        }
    }
}

/** How far through it is, as a line under its name. The remote comes in on the [chosen] one, by [open]. */
@Composable
private fun SeasonPill(season: Item, chosen: Boolean, open: WayIn, onClick: () -> Unit) {
    val all = season.childCount ?: 0
    val watched = season.unplayedCount?.takeIf { all > 0 }?.let { (all - it).toFloat() / all } ?: 0f
    TvPill(onClick, if (chosen) Modifier.wayIn(open) else Modifier, selected = chosen) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(season.name)
                if (watched >= 1f) Mark(Symbols.check, Modifier.padding(start = 6.dp), 14.dp)
            }
            val colour = LocalContentColor.current
            if (watched > 0f && watched < 1f) WatchedBar(watched, Modifier.padding(top = 3.dp).width(56.dp).height(2.dp), colour, colour.copy(alpha = 0.25f))
        }
    }
}

/**
 * A season's episodes. Right past the last goes on into the next season, and Left past the first into the one before.
 * [on] is told which one the remote is on.
 */
@Composable
internal fun EpisodeRow(state: AppState, server: Server, page: TitlePage, show: Item, on: (Item) -> Unit) {
    page.noEpisodes?.let { return Unanswered(it, again = page::again) }
    val episodes = page.listed
    if (episodes.isEmpty()) {
        if (page.episodes.isNotEmpty()) Text("Nothing left to watch in ${page.season?.name}.", Modifier.padding(TvSpace.margin, 24.dp), color = Palette.textSecondary)
        return
    }
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val place = LocalPlace.current
    val spots = remember { HashMap<String, FocusRequester>() }
    var here by remember { mutableStateOf<String?>(null) }
    val first = remember { WayIn() }
    val start = opensAt(episodes, page.next?.id)
    // Which way the remote is going into another season, until its episodes are there.
    var turning by remember { mutableIntStateOf(0) }

    suspend fun goTo(at: Int) {
        row.scrollToItem(at)
        delay(50)
        runCatching { spots.getValue(episodes[at].id).requestFocus() }
    }
    LaunchedEffect(page.episodesOf, page.next?.id) {
        if (turning != 0) { goTo(if (turning > 0) 0 else episodes.lastIndex); turning = 0 }
        else if (here == null && !place.returning) row.scrollToItem(start)
    }

    if (episodes.size > 20) Jumps(episodes) { scope.launch { goTo(it) } }
    LazyRow(Modifier.onPreviewKeyEvent { e ->
        val key = e.nativeKeyEvent
        val by = when (key.keyCode) { KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_DPAD_LEFT -> -1; else -> 0 }
        val atEnd = here == (if (by > 0) episodes.last() else episodes.first()).id
        if (by == 0 || !atEnd || key.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        // A held button stops at the end of the season.
        if (key.repeatCount == 0 && page.turn(by)) turning = by
        true
    }.entered(first), row, PaddingValues(horizontal = TvSpace.margin, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
        val season = page.seasons.firstOrNull { it.id == page.episodesOf }
        val cover = season?.let { ownCover(it, show) }
        itemsIndexed(episodes, key = { _, episode -> episode.id }) { i, episode ->
            val led = i == 0 && cover != null
            val spot = remember(episode.id) { spots.getOrPut(episode.id) { FocusRequester() } }
            Row((if (led) Modifier.bringIntoViewResponder(WithCover) else Modifier).then(if (i == start) Modifier.wayIn(first) else Modifier), Arrangement.spacedBy(TvSpace.cardGap)) {
                if (led) AsyncImage(server.imageUrl(season!!.id, "Primary", cover, 240), season.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.height(135.dp).aspectRatio(CardShape.Poster.ratio).clip(RoundedCornerShape(10.dp)).background(Palette.surface))
                Box(Modifier.onFocusChanged { if (it.hasFocus) { here = episode.id; on(episode) } else if (here == episode.id) here = null }
                    .focusRequester(spot)) { Episode(state, server, episode, episode.id == page.next?.id) }
            }
        }
    }
}

/** The season's cover stands before its first episode, and is scrolled to with it. */
private object WithCover : BringIntoViewResponder {
    override fun calculateRectForParent(localRect: Rect): Rect = localRect.copy(left = 0f)
    override suspend fun bringChildIntoView(localRect: () -> Rect?) = Unit
}

/** The tag of [season]'s own picture. One with none is given the show's, which says nothing on the show's page. */
internal fun ownCover(season: Item, show: Item): String? = season.primaryTag?.takeIf { it != show.primaryTag }

/** Along a long season ten at a time. */
@Composable
private fun Jumps(episodes: List<Item>, goTo: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = TvSpace.margin), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items((episodes.indices step 10).toList()) { from ->
            val to = minOf(from + 9, episodes.lastIndex)
            TvPill({ goTo(from) }) { Text("${episodes[from].indexNumber ?: (from + 1)}–${episodes[to].indexNumber ?: (to + 1)}") }
        }
    }
}

/** A still, and what happens in it. The [next] to watch is outlined. */
@Composable
private fun Episode(state: AppState, server: Server, episode: Item, next: Boolean) {
    val hidden = state.settings.hides(episode)
    var chosen by remember { mutableStateOf(false) }
    Column(Modifier.width(240.dp).onFocusChanged { chosen = it.hasFocus }) {
        CardPicture(episode, server, CardShape.Wide, over = {
            if (next) Box(Modifier.matchParentSize().border(2.dp, Palette.accent.copy(alpha = 0.8f), RoundedCornerShape(10.dp)))
            if (chosen) Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(9.dp).size(28.dp), Color.White)
        }) { state.push(if (state.settings.episodesOpenPage) Screen.Detail(episode.id) else Screen.Player(episode.id, null)) }
        Text(episodeCaption(episode).uppercase(), Modifier.padding(top = 8.dp), color = Palette.textMuted, maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold))
        if (!hidden) Text(episode.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
        Text(if (hidden) "Hidden until you watch it" else episode.overview.orEmpty(), Modifier.padding(top = 4.dp), maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = Palette.textSecondary)
    }
}
