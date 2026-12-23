package app.lumiere.android.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.Item
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import app.lumiere.android.cache.episodesOrSaved
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.imageFor
import coil.compose.AsyncImage

private val name = TextStyle(fontSize = 13.sp, color = Color.White)

/** The season's episodes in a row, the one playing marked. Choosing another plays it from where it was left. */
@Composable
internal fun SeasonRow(film: Film, card: Dp, padding: PaddingValues) {
    val current = film.item ?: return
    val list = rememberLazyListState()
    val answer by produceState<Result<List<Item>>?>(null, current.id) {
        val series = current.seriesId ?: return@produceState
        value = tryTo { film.state.episodesOrSaved(series, current.seasonId) }
    }
    val episodes = answer?.getOrNull().orEmpty()
    LaunchedEffect(answer) { list.scrollToItem((episodes.indexOfFirst { it.id == current.id } - 1).coerceAtLeast(0)) }
    answer?.exceptionOrNull()?.let { Text(it.inWords(), Modifier.padding(padding), style = name) }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = padding) {
        items(episodes, key = { it.id }) { e ->
            val playing = e.id == current.id
            val hidden = !playing && film.state.settings.hides(e)
            Column(Modifier.width(card), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusCard { if (playing) film.over = null else film.open(e.id, null) }
                    .clip(RoundedCornerShape(8.dp)).background(Palette.surface)) {
                    if (!hidden) AsyncImage(imageFor(e, film.server, CardShape.Wide, 480), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    if (playing) Tag("Now Playing", Modifier.align(Alignment.TopStart))
                }
                Text(if (hidden) "Episode ${e.indexNumber ?: ""}" else listOfNotNull(e.indexNumber?.let { "$it." }, e.name).joinToString(" "),
                    style = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A small white label in a card's corner. */
@Composable
internal fun Tag(text: String, modifier: Modifier) {
    Text(text, modifier.padding(6.dp).background(Color.White, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp),
        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black))
}

/** The phone's: the episodes along the foot of the picture. A tap elsewhere, or Back, closes them. */
@Composable
internal fun EpisodeStrip(film: Film) {
    BackHandler { film.over = null }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { film.over = null }
        .background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))), contentAlignment = Alignment.BottomStart) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(film.item?.seasonName ?: "Episodes", Modifier.padding(start = 48.dp), style = IosType.title, color = Color.White)
            SeasonRow(film, 240.dp, PaddingValues(horizontal = 48.dp, vertical = 12.dp))
        }
    }
}
