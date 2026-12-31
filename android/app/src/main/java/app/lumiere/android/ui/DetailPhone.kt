package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Person
import app.lumiere.android.api.Server
import app.lumiere.android.api.personImage

/** A show's episodes, a season at a time. The seasons, and what can be done with one, are in the menu under its name. */
@Composable
internal fun Episodes(state: AppState, server: Server, page: TitlePage) {
    Column(Modifier.padding(top = 22.dp)) {
        SeasonMenu(state, page)
        page.noEpisodes?.let { return@Column Unanswered(it, again = page::again) }
        val row = rememberLazyListState()
        val place = LocalPlace.current
        LaunchedEffect(page.episodesOf, page.next?.id) {
            if (page.episodes.isNotEmpty() && !place.returning) row.scrollToItem(opensAt(page.episodes, page.next?.id))
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(page.episodes, key = { it.id }) { EpisodeCard(state, server, it) }
        }
    }
}

@Composable
private fun SeasonMenu(state: AppState, page: TitlePage) {
    var open by remember { mutableStateOf(false) }
    val season = page.season
    val name = season?.name ?: "Season"
    fun choose(what: () -> Unit): () -> Unit = { open = false; what() }
    Box(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = IosType.title, color = Palette.textPrimary)
            Icon(Icons.Default.KeyboardArrowDown, "Choose a season", Modifier.size(26.dp), Palette.textSecondary)
        }
        DropdownMenu(open, { open = false }, containerColor = Palette.surfaceRaised) {
            page.seasons.forEach { s ->
                val left = s.unplayedCount ?: 0
                DropdownMenuItem({ Text(if (left > 0) "${s.name}  ·  $left new" else s.name, color = if (s.id == season?.id) Palette.accent else Palette.textPrimary) },
                    choose { page.season = s })
            }
            HorizontalDivider(color = Palette.border)
            val missing = page.episodes.count { state.downloads.find(it.id) == null }
            if (missing > 0) DropdownMenuItem({ Text("Download $name ($missing)") }, choose { page.saveSeason() })
            page.item?.takeIf { it.isSeries }?.let { show -> DropdownMenuItem({ Text("Keep Episodes Ready…") }, choose { state.push(Screen.SavedShow(show)) }) }
            if (page.episodes.any { !it.played }) DropdownMenuItem({ Text("Mark $name as Watched") }, choose { page.markSeason(true) })
            else if (page.episodes.isNotEmpty()) DropdownMenuItem({ Text("Mark $name as Unwatched") }, choose { page.markSeason(false) })
        }
    }
}

@Composable
private fun EpisodeCard(state: AppState, server: Server, episode: Item) {
    val hidden = state.settings.hides(episode)
    Column(Modifier.width(270.dp)) {
        CardPicture(episode, server, CardShape.Wide, over = {
            if (state.downloads.find(episode.id) != null) Icon(Icons.Default.DownloadDone, "Downloaded",
                Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(5.dp).size(14.dp), Color.White)
        }) { state.push(Screen.Player(episode.id, null)) }
        IosCaption(episodeCaption(episode), Modifier.padding(top = 8.dp))
        if (!hidden) Text(episode.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (hidden) "Hidden until you watch it" else episode.overview.orEmpty(), style = IosType.footnote, color = Palette.textSecondary, maxLines = 3,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Cast(people: List<Person>, server: Server, open: (Person) -> Unit) = PhoneRow("Cast & Crew") {
    // Without keys: one person can be credited twice.
    items(people.take(30)) { person ->
        Column(Modifier.width(88.dp).iosClick { open(person) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Portrait(person.name, person.imageTag?.let { server.personImage(person.id, it) }, Modifier.padding(bottom = 6.dp).size(84.dp))
            Text(person.name, style = IosType.footnote, color = Palette.textPrimary, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            Text(partOf(person), style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What there is to know of the title and its file, in two columns. */
@Composable
internal fun Facts(facts: List<Pair<String, String>>) {
    if (facts.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp), Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(color = Palette.border, thickness = 0.5.dp)
        Text("Information", style = IosType.title, color = Palette.textPrimary)
        facts.chunked(2).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                line.forEach { (name, fact) ->
                    Column(Modifier.weight(1f)) {
                        Text(name, style = IosType.headline.copy(fontSize = 14.sp), color = Palette.textPrimary)
                        Text(fact, style = IosType.footnote, color = Palette.textSecondary)
                    }
                }
                if (line.size == 1) Spacer(Modifier.weight(1f).height(1.dp))
            }
        }
    }
}
