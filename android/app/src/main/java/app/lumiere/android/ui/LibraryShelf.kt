package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.Server
import app.lumiere.android.api.library
import app.lumiere.android.api.shuffleFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A library as it is being looked through: what is chosen over its grid, and its titles read so far. */
@Stable
class LibraryShelf(private val state: AppState, private val server: Server, private val userId: String, private val library: String) {
    var query by mutableStateOf(state.libraryQueries[library] ?: LibraryQuery())
        private set
    var pages by mutableStateOf(read(query))
        private set

    fun ask(new: LibraryQuery) {
        if (new == query) return
        query = new
        state.libraryQueries[library] = new.lasting
        pages = read(new)
    }

    private fun read(q: LibraryQuery) = Pages(PAGE, Item::id,
        saved = { start, count -> withContext(Dispatchers.IO) { state.cache.page(library, start, count, q) } },
        load = { start, count -> server.library(userId, library, start, count, q) })

    private companion object { const val PAGE = 60 }
}

/** [library]'s shelf: the same one when its page is come back to. */
@Composable
fun shelfOf(state: AppState, server: Server, userId: String, library: String): LibraryShelf =
    kept("shelf $library") { LibraryShelf(state, server, userId, library) }

/** A title of [library] picked at random, playing from its start. */
fun AppState.shuffle(library: Item) = act {
    val server = server ?: return@act
    val userId = session?.userId ?: return@act
    val pick = server.shuffleFrom(userId, library)
    if (pick == null) Notice.failed("Nothing here to play.") else push(Screen.Player(pick.id, 0.0))
}
