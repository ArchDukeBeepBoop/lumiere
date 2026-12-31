package app.lumiere.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.albums
import app.lumiere.android.api.artists
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tracks
import app.lumiere.android.api.tryTo
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.tv.Letters
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.SteeredList
import app.lumiere.android.ui.SteeredPage
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.kept
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** What of one music library goes by the words typed. */
@Stable
class MusicFinder(private val server: Server, private val userId: String, private val library: String) {
    var term by mutableStateOf("")
    var artists by mutableStateOf<List<ArtistGroup>>(emptyList())
        private set
    var albums by mutableStateOf<List<Item>>(emptyList())
        private set
    var songs by mutableStateOf<List<Item>>(emptyList())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** How often it has been asked again by hand. */
    var asks by mutableIntStateOf(0)
        private set
    private var answered by mutableStateOf<String?>(null)
    private val words: String get() = term.trim()

    /** Answered, and nothing goes by these words. */
    val nothing: Boolean get() = words.isNotEmpty() && words == answered && artists.isEmpty() && albums.isEmpty() && songs.isEmpty()

    fun again() { problem = null; asks++ }

    suspend fun look() {
        problem = null
        val words = words
        if (words.isEmpty()) { artists = emptyList(); albums = emptyList(); songs = emptyList(); answered = null; return }
        if (words == answered) return
        delay(300)
        tryTo { ask(words) }.onSuccess { answered = words }.onFailure { problem = it.inWords() }
    }

    /** All three before any is shown, or the page would move with each. */
    private suspend fun ask(words: String) = coroutineScope {
        val named = mapOf("SearchTerm" to words)
        val who = async { ArtistGroups.group(server.artists(userId, library, 0, 40, words)) }
        val records = async { server.albums(userId, library, 0, 30, narrowed = named) }
        val tracks = async { server.tracks(userId, library, 0, 30, listOf("SortName"), narrowed = named) }
        val found = Triple(closest(words, who.await()) { it.item.name }, closest(words, records.await()) { it.name }, closest(words, tracks.await()) { it.name })
        artists = found.first; albums = found.second; songs = found.third.take(10)
    }
}

/** Those that begin with [words] first, then those with a word that does, each in the order they had. */
internal fun <T> closest(words: String, found: List<T>, name: (T) -> String): List<T> = found.sortedBy {
    val said = name(it)
    if (said.startsWith(words, ignoreCase = true)) 0 else if (said.contains(" $words", ignoreCase = true)) 1 else 2
}

/** The music library searched on a TV: letters to sweep along, and the artists, albums and songs below, filling in with every press. */
@Composable
internal fun TvMusicSearch(state: AppState, server: Server, library: String) {
    val userId = state.session?.userId ?: return
    val finder = kept("music finder") { MusicFinder(server, userId, library) }
    LaunchedEffect(finder, finder.term, finder.asks) { finder.look() }
    // The phone's keyboard types here while this page is open.
    DisposableEffect(finder) {
        RemoteHost.typing = { finder.term = it }
        onDispose { RemoteHost.typing = null }
    }
    val first = remember { FocusRequester() }
    StartOn(first)
    val list = rememberLazyListState()
    var at by remember { mutableStateOf<String?>(null) }
    val parts = listOfNotNull("words", "artists".takeIf { finder.artists.isNotEmpty() }, "albums".takeIf { finder.albums.isNotEmpty() }, "songs".takeIf { finder.songs.isNotEmpty() })
    SteeredList(list, parts.indexOf(at).takeIf { it >= 0 }, landing = 0f)
    SteeredPage {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 240.dp)) {
            for (part in parts) item(part) {
                Box(Modifier.onFocusChanged { if (it.hasFocus) at = part }) {
                    when (part) {
                        "words" -> Typed(finder, first)
                        "artists" -> TvShelf("Artists", null, finder.artists, { it.item.id }, margins = 0.dp) { g, on ->
                            Box(on.width(130.dp)) { ArtistCard(g, server) { state.push(Screen.Artist(g.item, library, g.ids, g.imageId, g.imageTag)) } }
                        }
                        "albums" -> TvShelf("Albums", null, finder.albums, { it.id }, margins = 0.dp) { album, on ->
                            Record(album, server, 150.dp, state.settings.variedShelves, TvType.meta, on.focusCard { state.push(Screen.Album(album.id)) })
                        }
                        else -> TvSongs("Songs", finder.songs, server, numbered = false) { state.listen(finder.songs, it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Typed(finder: MusicFinder, first: FocusRequester) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val inLine = Modifier.padding(horizontal = TvSpace.margin)
    Text(finder.term.ifEmpty { "An artist, an album or a song" }, inLine, style = TvType.title.copy(fontSize = 26.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (finder.term.isEmpty()) Palette.textMuted else Palette.textPrimary)
    Letters(finder.term, { finder.term = it }, first)
    finder.problem?.let { Unanswered(it, again = finder::again) }
    if (finder.nothing) Text("No music by that name.", inLine, style = MaterialTheme.typography.bodyMedium)
}
