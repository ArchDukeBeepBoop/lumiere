package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.SavedSearch
import app.lumiere.android.api.Item
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import app.lumiere.android.enough
import app.lumiere.android.latestFirst
import app.lumiere.android.peopleNamed
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** A search, the same on a phone and a TV: the words typed, and what of this room goes by them. */
@Stable
class Finder(private val state: AppState) {
    var term by mutableStateOf("")
    var titles by mutableStateOf<List<Item>>(emptyList())
        private set
    var people by mutableStateOf<List<Item>>(emptyList())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** How often it has been asked again by hand. */
    var asks by mutableIntStateOf(0)
        private set
    /** The words last answered. */
    private var answered by mutableStateOf<String?>(null)

    private val words: String get() = term.trim()

    /** Too little typed to go by: one letter would find half the library. */
    val idle: Boolean get() = words.length < 2

    /** The Mac has answered, and nothing goes by these words. */
    val nothing: Boolean get() = words == answered && titles.isEmpty() && people.isEmpty()

    /** What was searched for before and found. The private room's searches are its own, and gone once it shuts. */
    val earlier: List<String> get() = if (state.roomOpen) state.roomSearches else state.settings.recentSearches

    /** The searches kept in this room. */
    val kept: List<SavedSearch> get() = state.savedSearches.all(state.roomOpen)

    /** There is something to keep, and it is these words' own. */
    val keepable: Boolean get() = !idle && words == answered && titles.isNotEmpty()

    /** Kept already, with the same titles. */
    val isKept: Boolean get() = state.savedSearches.named(words, state.roomOpen)?.ids == titles.map { it.id }

    fun keep() {
        if (state.savedSearches.save(words, titles.map { it.id }, state.roomOpen)) Notice.show("Saved. It waits in Search.")
        else Notice.failed("The saved searches can't be read, so nothing was changed.")
    }

    fun again() { problem = null; asks++ }

    fun forgetEarlier() { if (state.roomOpen) state.roomSearches = emptyList() else state.settings.clearSearches() }

    suspend fun look() {
        problem = null
        val words = words
        if (idle) { titles = emptyList(); people = emptyList(); answered = null; return }
        // Come back to, it is asked for again: one of them may have been watched since.
        val known = words == answered
        if (!known) delay(300)
        tryTo { ask(words) }.onFailure {
            if (!known) { titles = emptyList(); people = emptyList(); problem = it.inWords() }
            return
        }
        answered = words
        // Not every word passed on the way to the one that was meant.
        delay(1_500)
        if (nothing) return
        if (state.roomOpen) state.roomSearches = latestFirst(words, state.roomSearches) else state.settings.rememberSearch(words)
    }

    private suspend fun ask(words: String) = coroutineScope {
        val server = state.server ?: return@coroutineScope
        val userId = state.session?.userId ?: return@coroutineScope
        // The titles are what is looked for: a search does without the people when only they don't come.
        val named = async { tryTo { state.peopleNamed(words) }.getOrDefault(emptyList()) }
        val found = state.enough(40) { server.search(userId, words, it) }
        people = named.await()
        titles = found.sortedBy(::place)
    }

    /** Films and shows first. Episodes last: there are the most of them. */
    private fun place(title: Item): Int = when {
        title.isSeries || title.type == "Movie" -> 0
        title.isAlbum -> 1
        title.isAudio -> 2
        title.isEpisode -> 4
        else -> 3
    }
}

@Composable
fun rememberFinder(state: AppState): Finder {
    val finder = kept("finder") { Finder(state) }
    LaunchedEffect(finder) { state.savedSearches.run { again?.let { finder.term = it }; again = null } }
    LaunchedEffect(finder, finder.term, finder.asks) { finder.look() }
    return finder
}
