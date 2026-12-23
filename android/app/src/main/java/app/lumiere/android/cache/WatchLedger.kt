package app.lumiere.android.cache

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import app.lumiere.android.OnePerApp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.ifThere
import app.lumiere.android.api.isOver
import app.lumiere.android.api.playedSince
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Where each title was left and whether it was watched, kept here first and sent to the Mac after, so that marks and
 * places work with no connection. What the Mac hasn't heard is sent again once it answers.
 */
class WatchLedger(private val store: SharedPreferences) {
    /** [pending]: the Mac has yet to hear of it. [marked]: of [played] too, which it counts each time it is told. */
    data class Entry(val ticks: Long, val played: Boolean?, val at: Long, val pending: Boolean, val marked: Boolean)

    private val sending = Mutex()
    /** Bumped on every change, for screens that show progress. */
    val version = mutableIntStateOf(0)

    fun get(id: String): Entry? = store.getString(id, null)?.let { s ->
        runCatching { JSONObject(s).let { o ->
            val waits = o.optBoolean("q")
            Entry(o.optLong("t"), if (o.has("p")) o.getBoolean("p") else null, o.optLong("at"), waits, o.optBoolean("m", waits && o.has("p")))
        } }.getOrNull()
    }

    private fun put(id: String, e: Entry) {
        store.edit().putString(id, JSONObject().put("t", e.ticks).put("at", e.at).put("q", e.pending).put("m", e.marked)
            .apply { e.played?.let { put("p", it) } }.toString()).apply()
        version.intValue++
    }

    /** Where playback is now; [sent] when the Mac already has it. */
    @Synchronized fun position(id: String, ticks: Long, sent: Boolean) {
        val old = get(id)
        val marked = old?.marked == true
        put(id, Entry(ticks, old?.played, System.currentTimeMillis(), !sent || marked, marked))
    }

    /** Watched or not. Either way it starts from the beginning the next time, as it does on the Mac. */
    @Synchronized fun played(id: String, played: Boolean, sent: Boolean) = put(id, Entry(0, played, System.currentTimeMillis(), !sent, !sent))

    /** The item as this device last left it, where that is newer than what the Mac said. */
    fun apply(item: Item, trustServer: Boolean = true): Item {
        val e = get(item.id) ?: return item
        if (trustServer && !e.pending) return item
        // One being watched again is watched, and has a place too. A mark the Mac has heard may have been taken back there since.
        val over = isOver(e.ticks, item.runtimeTicks)
        val mark = e.played?.takeIf { e.marked || !trustServer }
        return item.copy(positionTicks = if (over) 0 else e.ticks, played = over || mark ?: item.played)
    }

    fun apply(items: List<Item>, trustServer: Boolean = true) = items.map { apply(it, trustServer) }

    /** Whether there is somewhere in [item] to go back to, as this device last knew it. */
    fun holdsPlaceOf(item: Item): Boolean = apply(item, trustServer = false).positionTicks > 0

    /** Marks watched, here at once and on the Mac when it can be reached. Kept here even when what asked for it goes away meanwhile. */
    suspend fun setPlayed(server: Server?, id: String, played: Boolean) {
        val sent = server != null && runCatching { server.setPlayed(id, played) }.isSuccess
        played(id, played, sent)
    }

    /** Takes a mark back: the title is as it [was], and where it was left too, which goes with every mark. */
    suspend fun putBack(server: Server?, was: Item) {
        setPlayed(server, was.id, was.played)
        if (was.positionTicks > 0) position(was.id, was.positionTicks, server?.reportStopped(was.id, was.positionTicks) == true)
    }

    /** Sends the Mac everything it has not yet heard; true when nothing is left waiting. */
    suspend fun flush(server: Server, userId: String): Boolean = flush { id, e ->
        tryTo {
            // Gone from the Mac, or played on another device since, which is newer: there is nothing to tell. The Mac's clock
            // may be a little ahead of this one.
            val there = ifThere { server.item(userId, id) }
            if (there == null || there.playedSince(e.at + 5 * 60_000)) return@tryTo
            if (e.marked && e.played != null) server.setPlayed(id, e.played)
            if (!e.marked || e.ticks > 0) check(server.reportStopped(id, e.ticks))
        }.isSuccess
    }

    internal suspend fun flush(send: suspend (String, Entry) -> Boolean): Boolean = sending.withLock {
        withContext(Dispatchers.IO) {
            var all = true
            for (id in store.all.keys.toList()) {
                val e = get(id)?.takeIf { it.pending } ?: continue
                if (!send(id, e) || !heard(id, e)) all = false
            }
            all
        }
    }

    /** The Mac has [sent]. False when the title has moved on since: the newer place still waits, and is not written over. */
    @Synchronized private fun heard(id: String, sent: Entry): Boolean {
        if (get(id) != sent) return false
        put(id, sent.copy(pending = false))
        return true
    }

    /** Another account signs in: the last one's marks are not theirs. */
    fun forget() {
        store.edit().clear().apply()
        version.intValue++
    }

    val waiting: Int get() = store.all.keys.count { get(it)?.pending == true }

    companion object : OnePerApp<WatchLedger>({ WatchLedger(it.getSharedPreferences("lumiere.ledger", Context.MODE_PRIVATE)) })
}
