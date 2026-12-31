package app.lumiere.android.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A long list, read from the Mac [size] at a time as its end comes into view. A page that did not come is not the end of
 * the list: [problem] says why, and [more] asks again. [saved] is this device's own copy, shown until the Mac's answer
 * comes and in its place when there is none. Only what [keep] allows is shown.
 */
@Stable
class Pages<T>(
    private val size: Int,
    val id: (T) -> String,
    private val saved: suspend (start: Int, count: Int) -> List<T> = { _, _ -> emptyList() },
    private val keep: (T) -> Boolean = { true },
    private val load: suspend (start: Int, count: Int) -> List<T>,
) {
    var rows by mutableStateOf<List<T>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var ended by mutableStateOf(false)
        private set
    /** How often it has been asked again by hand. */
    var asks by mutableIntStateOf(0)
        private set
    /** How many have been asked for. Not how many are shown: one that comes twice is shown once, and some are kept back. */
    var asked by mutableIntStateOf(0)
        private set

    /** All that have come, once each, in order. */
    private var read: List<T> = emptyList()
        set(all) { field = all.distinctBy(id); rows = field.filter(keep) }

    /** Nothing to show yet, and no word on why. */
    val waiting: Boolean get() = rows.isEmpty() && problem == null && !ended

    /** Whether the row at [index] is near enough the end to read on. */
    fun wants(index: Int): Boolean = !ended && problem == null && index >= rows.size - size / 2

    /** One reading at a time: a jump and the list's own scrolling would both add the same page, and skip the one after it. */
    private val turn = Mutex()

    suspend fun more(count: Int = size) = turn.withLock {
        if (!ended) reading {
            val first = asked == 0
            if (first && read.isEmpty()) read = saved(0, count)
            val page = tryTo { load(asked, count) }.getOrElse { e ->
                saved(asked, count).ifEmpty { problem = e.inWords(); return@reading }
            }
            val before = if (first) emptyList() else read
            read = before + page
            asked += page.size
            ended = page.size < count || read.size == before.size
        }
    }

    /** Reads on until [wanted] has come, many at a time. Where it is, or null when it never does. */
    suspend fun upTo(wanted: String): Int? {
        while (true) {
            rows.indexOfFirst { id(it) == wanted }.takeIf { it >= 0 }?.let { return it }
            if (ended || problem != null) return null
            more(maxOf(size, 500))
        }
    }

    fun again() { problem = null; asks++ }

    /**
     * The rows round the one shown at [at] once more, for a page come back to: one may have been watched or starred since.
     * Only those: a library read to its end is thousands. No answer changes nothing.
     */
    suspend fun refresh(at: Int = 0) {
        if (asked == 0) return more()
        turn.withLock { reading {
            val here = rows.getOrNull(at)?.let(read::indexOf)?.coerceAtLeast(0) ?: 0
            val start = (here / size - 1).coerceAtLeast(0) * size
            val count = minOf(3 * size, asked - start)
            val fresh = tryTo { load(start, count) }.getOrElse { return@reading }
            read = read.take(start) + fresh + read.drop(start + count)
            if (start + count == asked) {
                asked = start + fresh.size
                if (fresh.size < count) ended = true
            }
        } }
    }

    private inline fun reading(work: () -> Unit) {
        loading = true
        problem = null
        try { work() } finally { loading = false }
    }
}

/** Reads [pages] on as [last], the lowest row on screen, nears their end; [first] is the highest. */
@Composable
private fun <T> ReadOn(pages: Pages<T>, first: () -> Int, last: () -> Int?) {
    WhileSeen(pages, pages.asks, LocalChanges.current) {
        pages.refresh(first())
        snapshotFlow { pages.asked to pages.wants(last() ?: 0) }.collect { (_, wants) -> if (wants) pages.more() }
    }
}

@Composable
fun <T> ReadOn(pages: Pages<T>, grid: LazyGridState) =
    ReadOn(pages, { grid.firstVisibleItemIndex }) { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index }

@Composable
fun <T> ReadOn(pages: Pages<T>, list: LazyListState) =
    ReadOn(pages, { list.firstVisibleItemIndex }) { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index }

/**
 * What follows the last row read: why there are no more, or that there is nothing at all. It goes into a list without a key:
 * a list keeps to what it showed first, and would follow this down past everything that comes in above it.
 */
@Composable
fun Foot(pages: Pages<*>, none: String = "Nothing here yet.") {
    val problem = pages.problem
    if (problem != null) Unanswered(problem, again = pages::again)
    else if (pages.ended && pages.rows.isEmpty()) NothingHere(none)
}
