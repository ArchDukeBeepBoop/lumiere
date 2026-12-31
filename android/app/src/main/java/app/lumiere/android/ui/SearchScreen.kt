package app.lumiere.android.ui

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.GenreCard
import app.lumiere.android.SavedSearch
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.genreCards
import app.lumiere.android.open

/** The phone's Search tab: earlier searches and the genres until something is typed, then people and titles. */
@Composable
fun SearchScreen(state: AppState) {
    val server = state.server ?: return
    val finder = rememberFinder(state)
    // The page does without them until they come.
    val genres = answer("genres", state.privateLibraries) { state.genreCards() }.value.orEmpty()
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 40.dp)) {
            item { IosLargeTitle("Search") }
            item { Field(finder) }
            if (finder.idle) {
                kept(finder) { state.push(Screen.SavedSearch(it)) }
                earlier(finder)
                categories(genres, server) { state.push(Screen.Genre(it.name)) }
            } else {
                if (finder.people.isNotEmpty()) item { People(finder.people, server) { state.open(it) } }
                if (finder.titles.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Top Results", style = IosType.title, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                        if (finder.keepable) Keep(finder)
                    }
                }
                items(finder.titles, key = { it.id }) { title -> Result(title, server) { state.open(title) } }
                finder.problem?.let { item { Unanswered(it, again = finder::again) } }
                if (finder.nothing) item {
                    Text("No results for “${finder.term.trim()}”", style = IosType.body, color = Palette.textSecondary, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp))
                }
            }
        }
        IosCollapsedTitle(list, "Search")
    }
}

@Composable
private fun Field(finder: Finder) {
    val context = LocalContext.current
    val speech = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a title, a show or a person")
    }
    val canSpeak = remember { speech.resolveActivity(context.packageManager) != null }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { heard ->
        heard.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { finder.term = it }
    }
    IosSearchField(finder.term, { finder.term = it }, "Shows, Movies, People and More") {
        if (canSpeak) Icon(Icons.Default.Mic, "Search by voice", Modifier.size(22.dp).clickable { listen.launch(speech) }, Palette.textSecondary)
    }
}

@Composable
private fun Keep(finder: Finder) {
    val kept = finder.isKept
    Row(Modifier.clip(RoundedCornerShape(10.dp)).then(if (kept) Modifier else Modifier.clickable(onClick = finder::keep)).padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val colour = if (kept) Palette.textSecondary else Palette.accent
        Icon(Marks.bookmark, null, Modifier.size(20.dp), colour)
        Text(if (kept) "Saved" else "Save", style = IosType.body, color = colour)
    }
}

private fun LazyListScope.kept(finder: Finder, onOpen: (String) -> Unit) {
    if (finder.kept.isEmpty()) return
    item { Text("Saved", Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp), style = IosType.title, color = Palette.textPrimary) }
    item { IosGroup(finder.kept.map { saved -> IosRow(saved.words, Marks.bookmark, counted(saved.ids.size, "title")) { onOpen(saved.words) } }) }
}

private fun LazyListScope.earlier(finder: Finder) {
    if (finder.earlier.isEmpty()) return
    item {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent Searches", style = IosType.title, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Text("Clear", style = IosType.body, color = Palette.accent, modifier = Modifier.clickable { finder.forgetEarlier() })
        }
    }
    items(finder.earlier.take(6)) { words ->
        Column(Modifier.fillMaxWidth().clickable { finder.term = words }.padding(start = 16.dp)) {
            Row(Modifier.padding(vertical = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp), Palette.textMuted)
                Text(words, style = IosType.body, color = Palette.accent)
            }
            HorizontalDivider(thickness = 0.5.dp, color = Palette.border)
        }
    }
}

private fun LazyListScope.categories(genres: List<GenreCard>, server: Server, onOpen: (GenreCard) -> Unit) {
    if (genres.isEmpty()) return
    item {
        Text("Browse Categories", style = IosType.title, color = Palette.textPrimary, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 10.dp))
    }
    items(genres.chunked(2), key = { it.first().name }) { two ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp)) {
            two.forEach { genre -> Category(genre, server, Modifier.weight(1f)) { onOpen(genre) } }
            if (two.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Category(genre: GenreCard, server: Server, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp)).background(Palette.surfaceRaised).iosClick(onClick)) {
        genre.picture?.let { Cover(imageFor(it, server, CardShape.Wide, 420), null, Modifier.matchParentSize()) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
        Text(genre.name, style = IosType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}

@Composable
private fun People(people: List<Item>, server: Server, onOpen: (Item) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(people, key = { it.id }) { person ->
            Column(Modifier.width(76.dp).iosClick { onOpen(person) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Portrait(person.name, person.primaryTag?.let { server.imageUrl(person.id, "Primary", it, 200) }, Modifier.size(70.dp), IosType.headline)
                Text(person.name, style = IosType.footnote, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Result(title: Item, server: Server, onClick: () -> Unit) {
    val music = title.isAlbum || title.isAudio
    val menu = LocalCardMenu.current
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { if (!music) menu?.invoke(title) }, onClick = onClick).padding(start = 16.dp)) {
        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Cover(if (music) server.imageUrl(title.albumId ?: title.id, "Primary", null, 160) else imageFor(title, server, CardShape.Poster, 160), title.name,
                Modifier.width(54.dp).aspectRatio(if (music) 1f else CardShape.Poster.ratio).clip(RoundedCornerShape(6.dp)).background(Palette.surfaceRaised))
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(title.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(about(title), style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(Modifier.padding(start = 66.dp), 0.5.dp, Palette.border)
    }
}

private fun about(title: Item): String = when {
    title.isEpisode -> listOfNotNull(title.seriesName, title.episodeLabel)
    title.isAlbum || title.isAudio -> listOfNotNull(title.kind, title.artistLine.ifEmpty { null })
    else -> listOfNotNull(title.kind, title.year?.toString())
}.joinToString(" · ")
