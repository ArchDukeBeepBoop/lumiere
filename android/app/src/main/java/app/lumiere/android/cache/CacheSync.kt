package app.lumiere.android.cache

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.Diagnostics
import app.lumiere.android.OnePerApp
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerError
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fills [LibraryCache] once, then keeps it up to date from the Mac's feed of changes: one request held open, answered as
 * soon as something changes. It runs while the app is on screen, and goes on from where it stopped, the first copy too ([FirstCopy]).
 */
class CacheSync(private val cache: LibraryCache) {
    var status by mutableStateOf("")
        private set
    /** In turn, so a copy being forgotten is never written to by the sync before it. */
    private val line = InTurn(CoroutineScope(SupervisorJob()))
    private var job: Job? = null
    private val first = FirstCopy(cache::meta, cache::setMeta)

    fun start(server: Server, userId: String) {
        if (job?.isActive == true) return
        job = line.take { follow(server, userId) }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Forget the copy: sign-out, or another server. */
    fun forget() {
        stop()
        line.take { cache.clear() }
    }

    private suspend fun CoroutineScope.follow(server: Server, userId: String) {
        var failures = 0
        while (isActive) {
            try {
                catchUp(server, userId)
                failures = 0
                status = "Up to date"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? ServerError)?.code == 404) { status = "This server is too old to keep a copy here. Update Lumiere on the Mac."; return }
                val unanswered = e is IOException
                status = if (unanswered) "Waiting for the server" else "Couldn't save the library here. Trying again."
                if (!unanswered && failures == 0) Diagnostics.note("library copy: ${e.javaClass.simpleName} at ${e.stackTrace.take(3).joinToString()}")
                failures++
                delay(1000L shl failures.coerceAtMost(6))
            }
        }
    }

    /** The whole copy the first time, then what has changed since; waits up to 25 seconds for something to. */
    private suspend fun catchUp(server: Server, userId: String) {
        val libraries = videoLibraries(server, userId)
        var token = cache.meta("token")?.toLongOrNull() ?: 0
        if (token == 0L) {
            // Taken before the read, so nothing changed during it is missed, however often it is interrupted.
            token = first.since() ?: changes(server, 0, 0).getLong("Next").also(first::begin)
            for ((id, name) in libraries) {
                status = "Saving $name…"
                readWhole(server, userId, id)
            }
            cache.setMeta("token", token.toString())
            first.over(libraries.keys)
            status = "Up to date"
        }
        val page = changes(server, token, 25)
        if (page.optBoolean("Reset")) { cache.setMeta("token", null); first.over(libraries.keys); return }
        apply(server, userId, page, libraries.keys)
        cache.setMeta("token", page.getLong("Next").toString())
    }

    /** The libraries kept here: video ones. Music is read live, as on the Mac. */
    private suspend fun videoLibraries(server: Server, userId: String): Map<String, String> {
        val body = server.get("UserViews", mapOf("userId" to userId))
        return JSONObject(body).items("Items")
            .filter { it.optString("CollectionType") !in setOf("music", "playlists", "boxsets") }
            .associate { it.getString("Id") to it.optString("Name") }
    }

    private suspend fun readWhole(server: Server, userId: String, libraryId: String) {
        var start = first.from(libraryId) ?: return
        if (start == 0) cache.clearLibrary(libraryId)
        while (true) {
            val items = JSONObject(server.get("Items", mapOf(
                "userId" to userId, "ParentId" to libraryId, "Recursive" to "true",
                "SortBy" to "SortName", "StartIndex" to "$start", "Limit" to "${FirstCopy.PAGE}", "Fields" to Server.FIELDS,
            ))).items("Items")
            cache.upsert(items, libraryId)
            start += items.size
            if (items.size < FirstCopy.PAGE) return first.whole(libraryId)
            first.reached(libraryId, start)
        }
    }

    private suspend fun apply(server: Server, userId: String, page: JSONObject, kept: Set<String>) {
        for (chunk in page.ids("Changed").chunked(100)) {
            val wanted = JSONObject(server.get("Items", mapOf(
                "userId" to userId, "Ids" to chunk.joinToString(","), "Fields" to Server.FIELDS,
            ))).items("Items").filter { it.optString("TopParentId") in kept }
            cache.upsert(wanted)
            // Changed into a library not kept here (or out of one).
            val here = wanted.map { it.optString("Id") }.toSet()
            cache.remove(chunk.filter { it !in here })
        }
        page.ids("Removed").takeIf { it.isNotEmpty() }?.let(cache::remove)
    }

    private suspend fun changes(server: Server, since: Long, wait: Int): JSONObject =
        JSONObject(server.get("Lumiere/Changes", mapOf(
            "since" to "$since", "limit" to "500", "wait" to if (wait > 0) "$wait" else null,
        )))

    private fun JSONObject.items(key: String): List<JSONObject> = (optJSONArray(key) ?: JSONArray()).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun JSONObject.ids(key: String): List<String> = (optJSONArray(key) ?: JSONArray()).let { a -> List(a.length()) { a.getString(it) } }

    companion object : OnePerApp<CacheSync>({ CacheSync(LibraryCache.of(it)) })
}
