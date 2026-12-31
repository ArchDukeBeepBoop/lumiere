package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Motion
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.downloads.save
import app.lumiere.android.list
import app.lumiere.android.playSeries
import coil.compose.AsyncImage

/**
 * A title on a phone: its picture under the status bar, on a page of its colour, then what can be done with it, its story,
 * its episodes or contents, and its cast, extras, related titles and facts.
 */
@Composable
fun DetailScreen(state: AppState, id: String, season: String? = null) {
    val server = state.server ?: return
    val page = titlePage(state, id, season)
    val item = page.item ?: return NotHere(state, page)
    val colour by produceState<Color?>(null, item.id) { value = ArtColour.of(server, item)?.let { Color(it.r, it.g, it.b) } }
    val ground = colour?.let { lerp(Color.Black, it, 0.38f) } ?: Palette.canvas
    val list = rememberLazyListState()
    val shown by barShown(list, heroHeight(PICTURE))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ground, 0.55f to ground, 1f to Palette.canvas))) {
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 48.dp)) {
            item("picture") { Picture(state, server, item, ground, list) }
            item("actions") { Actions(state, page, item) }
            item("about") { About(item) }
            if (page.seasons.isNotEmpty()) item("episodes") { Episodes(state, server, page) }
            titles("Contents", page.contents, server) { state.push(Screen.Detail(it.id)) }
            if (item.people.isNotEmpty()) item("cast") { Cast(item.people, server) { state.push(Screen.Person(it.id, it.name)) } }
            titles("Bonus Content", page.extras, server, CardShape.Wide) { state.push(Screen.Player(it.id, 0.0)) }
            titles("Related", page.similar, server) { state.push(Screen.Detail(it.id)) }
            item("tags") { Tags(state, item, Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) }
            item("facts") { Facts(factsOf(item) + fileFactsOf(page.streams)) }
        }
        IosTopBar(shown, item.name, leading = { BackCircle(state, shown) }, trailing = {
            IosCircle(Icons.Default.MoreHoriz, "More", { state.actionsFor = item }, Modifier.overPicture(shown), 34)
        })
    }
}

/** The picture's width is this much of its height. */
private const val PICTURE = 0.9f

private fun LazyListScope.titles(name: String, items: List<Item>, server: Server, shape: CardShape = CardShape.Poster, open: (Item) -> Unit) {
    if (items.isNotEmpty()) item(name) { PhoneRow(name) { items(items, key = { it.id }) { ItemCard(it, server, shape) { open(it) } } } }
}

/** While the title is asked for, and when it didn't come or the Mac has it no more. */
@Composable
private fun NotHere(state: AppState, page: TitlePage) {
    val problem = page.problem
    Box(Modifier.fillMaxSize().pageGround(), Alignment.Center) {
        when {
            problem == null -> CircularProgressIndicator(color = Palette.textSecondary)
            page.gone -> NothingHere("This title isn't on the Mac any more. It was moved or removed.")
            else -> Unanswered(problem, again = page::again)
        }
        Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(10.dp)) { BackCircle(state, 0f) }
    }
}

/** Dark behind a button while it is over the picture, and nothing once the bar is there. */
private fun Modifier.overPicture(bar: Float) = background(Color.Black.copy(alpha = 0.3f * (1f - bar)), CircleShape)

@Composable
private fun BackCircle(state: AppState, bar: Float) = IosCircle(Icons.AutoMirrored.Filled.ArrowBack, "Back", { state.pop() }, Modifier.overPicture(bar), 34)

/** It moves at half the page's speed, inside its own place: past that it would show below its fade. Over its foot is the title's logo or name, and what it is. */
@Composable
private fun Picture(state: AppState, server: Server, item: Item, ground: Color, list: LazyListState) {
    Box(Modifier.fillMaxWidth().height(heroHeight(PICTURE)).clipToBounds()) {
        AsyncImage(imageFor(item, server, CardShape.Wide, 1400), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().graphicsLayer {
            if (list.firstVisibleItemIndex == 0 && !Motion.reduced) translationY = list.firstVisibleItemScrollOffset * 0.5f
        })
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.2f to Color.Transparent, 0.55f to Color.Transparent,
            0.85f to ground.copy(alpha = 0.9f), 1f to ground)))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            if (item.isEpisode) Text(item.heading, Modifier.clickable { item.seriesId?.let { state.push(Screen.Detail(it, item.seasonId)) } }, style = IosType.headline,
                color = Color.White.copy(alpha = 0.85f))
            val name = @Composable {
                Text(item.name, style = IosType.largeTitle.copy(fontSize = 28.sp, lineHeight = 33.sp), color = Color.White, textAlign = TextAlign.Center, maxLines = 3,
                    overflow = TextOverflow.Ellipsis)
            }
            if (item.isEpisode) name() else TitleLogo(item, server, Modifier.height(92.dp).fillMaxWidth(0.75f), 700, Alignment.Center, name)
            IosCaption(listOfNotNull(item.episodeLabel ?: item.kind, item.genres.take(2).joinToString(", ").ifEmpty { null }, item.year?.toString(), item.length).joinToString(" · "),
                color = Color.White.copy(alpha = 0.75f))
        }
    }
}

/** Play, with "+" for Up Next and the download beside it. */
@Composable
private fun Actions(state: AppState, page: TitlePage, item: Item) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val next = page.plays
            if (next != null || item.isSeries) IosButton(page.playWords, {
                if (next?.isPlayable == true) state.push(Screen.Player(next.id, null)) else state.playSeries(next ?: item)
            }, Modifier.weight(1f), Icons.Default.PlayArrow)
            // Nothing from the private room goes into Up Next.
            if (!state.roomOpen && (item.isPlayable || item.isSeries) && item.positionTicks == 0L) {
                val listed = item.id in state.settings.watchlist
                IosCircle(if (listed) Icons.Default.Check else Icons.Default.Add, if (listed) "Remove from Up Next" else "Add to Up Next", { state.list(item, !listed) }, size = 48)
            }
            if (item.isPlayable) {
                val saved = state.downloads.find(item.id) != null
                IosCircle(if (saved) Icons.Default.DownloadDone else Icons.Default.Download, if (saved) "Downloaded" else "Download",
                    { if (saved) state.push(Screen.Downloads) else state.act { state.save(item) } }, size = 48)
            }
        }
        if (item.isPlayable) item.progress?.let { watched ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                WatchedBar(watched, Modifier.weight(1f), Color.White, Color.White.copy(alpha = 0.25f))
                Text(item.timeLeft.orEmpty(), style = IosType.footnote, color = Palette.textSecondary)
                Text("Start Over", Modifier.clickable { state.push(Screen.Player(item.id, 0.0)) }, style = IosType.footnote, color = Palette.accent)
            }
        }
        if (item.isPlayable && item.played) Text("✓ Watched", Modifier.clickable { page.mark(false) }, style = IosType.footnote, color = Palette.textSecondary)
    }
}

/** The story, three lines of it until it is tapped, and what the file is. */
@Composable
private fun About(item: Item) {
    var open by remember(item.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp)) {
        NotAllThere(item)
        item.overview?.let {
            Text(it, Modifier.clickable { open = !open }, style = IosType.body, color = Palette.textPrimary.copy(alpha = 0.9f), maxLines = if (open) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (badgesOf(item) + listOfNotNull(soundOf(item), item.communityRating?.let(::stars))).forEach {
                Text(it, Modifier.border(1.dp, Palette.textSecondary.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                    style = IosType.caption.copy(fontSize = 10.sp), color = Palette.textSecondary)
            }
        }
    }
}
