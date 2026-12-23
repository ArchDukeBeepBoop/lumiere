package app.lumiere.android.player

import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.appScope
import app.lumiere.android.cache.WatchLedger
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Tells the Mac that a title has started, how it is getting on and where it was left, and keeps the same in the device's ledger. */
internal class Reporter(private val server: Server, private val clock: Clock, private val ledger: WatchLedger, private val scope: CoroutineScope) {
    private val session = UUID.randomUUID().toString().replace("-", "")
    /** What was started. Nothing is reported of a title that never was: its place would be written over with zero. */
    private var itemId: String? = null
    /** It has started, and hasn't been told of as over. */
    val telling: Boolean get() = itemId != null
    private var counted = false

    private fun ticks(seconds: Double) = (seconds * TICKS_PER_SECOND).toLong()

    fun started(id: String) {
        itemId = id
        counted = false
        val at = ticks(clock.now())
        scope.launch { server.report("Sessions/Playing", id, at, session, false) }
    }

    fun progress() {
        val id = itemId ?: return
        val at = ticks(clock.now())
        val paused = !clock.player.isPlaying
        scope.launch { ledger.position(id, at, server.report("Sessions/Playing/Progress", id, at, session, paused)) }
    }

    /** Far enough to count as watched. Once in a showing: the Mac adds one to its play count each time it is told. */
    fun watched() {
        val id = itemId ?: return
        if (counted) return
        counted = true
        appScope.launch { ledger.setPlayed(server, id, true) }
    }

    /**
     * The report that brings Resume back to the right place, so it is sent from the app's scope: the screen's is ending.
     * One that is [finished] starts from the beginning the next time.
     */
    fun stopped(finished: Boolean) {
        val id = itemId ?: return
        if (finished) watched()
        itemId = null
        val at = if (finished) 0 else ticks(clock.now())
        appScope.launch {
            ledger.position(id, at, server.report("Sessions/Playing/Stopped", id, at, session, false))
        }
    }
}
