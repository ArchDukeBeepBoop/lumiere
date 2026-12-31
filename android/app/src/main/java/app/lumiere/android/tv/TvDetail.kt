package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.ArtColour
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.HeroArt
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.QuestGround
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.SteeredList
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.StripOverlay
import app.lumiere.android.ui.Tags
import app.lumiere.android.ui.TitlePage
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.kept
import app.lumiere.android.ui.now
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.tagsOf
import app.lumiere.android.ui.titlePage
import app.lumiere.android.ui.wayIn
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One band of the page. [landing]: how far down the screen it stands while the remote is in it. */
private class Band(val key: String, val landing: Float = 0.08f, val content: @Composable () -> Unit)

/**
 * A title on a TV: its picture, what it is and its buttons, then its episodes or contents, and its cast, extras and titles
 * like it. The page moves only as the remote goes from band to band.
 */
@Composable
fun TvDetailScreen(state: AppState, id: String, season: String? = null) {
    val server = state.server ?: return
    val page = titlePage(state, id, season)
    val item = page.item ?: return NotHere(state, page)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val play = remember { FocusRequester() }
    var at by remember { mutableStateOf(TOP) }
    var episode by remember { mutableStateOf<Item?>(null) }
    var over by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    var section by kept("section") { mutableStateOf("") }
    StartOn(play, after = 150)

    BoxWithConstraints(Modifier.fillMaxSize().pageGround()) {
        val tall = maxHeight
        Picture(state, server, item)
        val sections = sectionsOf(state, server, page, item)
        val bands = listOfNotNull(
            Band(TOP) { TitleTop(state, server, page, item, play, Modifier.height(tall * TvSpace.banner)) },
            Band("languages") {
                LanguageChips(state.settings, item, page.streams, Modifier.padding(start = TvSpace.margin, top = 2.dp, bottom = 6.dp), choose = { over = it }) { over = null }
            }.takeIf { Languages.of(page.streams, "Audio").isNotEmpty() },
            page.follows?.let { Band("follows") { NextInCard(it, server, Modifier.padding(start = TvSpace.margin, top = 4.dp, bottom = 8.dp)) { state.push(Screen.Detail(it.item.id)) } } },
            Band("seasons") { Seasons(page) }.takeIf { page.seasons.isNotEmpty() },
            Band("episodes", TvSpace.strip) { EpisodeRow(state, server, page, item) { episode = it } }.takeIf { page.seasons.isNotEmpty() },
            Band("contents") { TitleRow("Contents", page.contents, server) { state.push(Screen.Detail(it.id)) } }.takeIf { page.contents.isNotEmpty() },
            Band("sections") { SectionPills(sections.keys.toList(), section) { section = it } },
            Band("section") { (sections[section] ?: sections.values.first())() },
        )
        SteeredPage {
            LazyColumn(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                // The buttons are out of reach once the page has gone down, so Up from the band under them is taken there.
                val up = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && at == bands.getOrNull(1)?.key
                if (up) scope.launch { list.animateScrollToItem(0); delay(80); runCatching { play.requestFocus() } }
                up
            }, list, PaddingValues(bottom = tall * 0.6f)) {
                items(bands, key = { it.key }) { band -> Box(Modifier.onFocusChanged { if (it.hasFocus) at = band.key }) { band.content() } }
            }
        }
        SteeredList(list, bands.indexOfFirst { it.key == at }, bands.firstOrNull { it.key == at }?.landing ?: 0f)
        StripOverlay(page.listed.now(episode)?.let(state.settings::unspoiled), server, Modifier.fillMaxWidth().height(tall * TvSpace.strip), shown = at == "episodes")
        over?.invoke()
    }
}

private const val TOP = "top"

/** The picture over the top of the page, fading into the ground. In the headset it is framed, and the ground takes its colour. */
@Composable
private fun BoxScope.Picture(state: AppState, server: Server, item: Item) {
    if (Flavor.quest && !state.settings.questArtBackdrop) {
        LaunchedEffect(item.id) { ArtColour.of(server, item)?.let { QuestGround.tint = QuestGround.glowOf(it) } }
        HeroArt(item, server, Modifier.align(Alignment.TopEnd).padding(end = TvSpace.margin, top = 48.dp).fillMaxWidth(0.46f))
    } else Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.9f).fillMaxHeight(0.92f)) {
        AsyncImage(imageFor(item, server, CardShape.Wide, 1920), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Palette.canvas, 0.25f to Palette.canvas.copy(alpha = 0.5f), 0.5f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.canvas)))
    }
}

/** What stands behind the pills at the foot of the page, one at a time. */
private fun sectionsOf(state: AppState, server: Server, page: TitlePage, item: Item): Map<String, @Composable () -> Unit> = buildMap {
    if (item.people.isNotEmpty()) put("Cast & Crew") { Cast(item.people, server) { state.push(Screen.Person(it.id, it.name)) } }
    if (page.extras.isNotEmpty()) put("Extras") { TitleRow(null, page.extras, server, CardShape.Wide) { state.push(Screen.Player(it.id, 0.0)) } }
    if (page.similar.isNotEmpty()) put("More Like This") { TitleRow(null, page.similar, server) { state.push(Screen.Detail(it.id)) } }
    if (tagsOf(item).isNotEmpty()) put("Tags") { Tags(state, item, Modifier.padding(horizontal = TvSpace.margin, vertical = 12.dp)) }
    put("Information") { Information(item, page.streams) }
}

/** A section opens as the remote reaches its pill, so the remote comes in on the one that is open. */
@Composable
private fun SectionPills(names: List<String>, chosen: String, choose: (String) -> Unit) {
    val open = remember { WayIn() }
    val shown = chosen.takeIf { it in names } ?: names.first()
    LazyRow(Modifier.padding(top = 18.dp).entered(open), contentPadding = PaddingValues(horizontal = 50.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(names) { name ->
            TvPill({ choose(name) }, (if (name == shown) Modifier.wayIn(open) else Modifier).onFocusChanged { if (it.isFocused) choose(name) }, selected = name == shown) { Text(name) }
        }
    }
}

/** While the title is asked for, and when it didn't come or the Mac has it no more. */
@Composable
private fun NotHere(state: AppState, page: TitlePage) {
    val problem = page.problem
    val back = remember { FocusRequester() }
    if (problem != null) StartOn(back, page.gone)
    Box(Modifier.fillMaxSize().pageGround(), Alignment.CenterStart) {
        when {
            problem == null -> Unit
            !page.gone -> Unanswered(problem, again = page::again)
            else -> Column(Modifier.padding(TvSpace.margin), Arrangement.spacedBy(12.dp)) {
                Text("This title isn't on the Mac any more", style = TvType.title)
                Text("It was moved or removed.", style = MaterialTheme.typography.bodyMedium, color = Palette.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvPill({ state.pop() }, Modifier.focusRequester(back), selected = true) { Text("Back") }
                    TvPill({ state.tab(Screen.Search) }) { Text("Search for it") }
                }
            }
        }
    }
}
