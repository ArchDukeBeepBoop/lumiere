package app.lumiere.android.handoff

import android.app.Activity
import app.lumiere.android.AppState
import app.lumiere.android.Diagnostics
import app.lumiere.android.Flavor
import app.lumiere.android.Screen
import app.lumiere.android.api.Arrival
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.answer
import app.lumiere.android.api.arrival
import app.lumiere.android.api.tryTo
import app.lumiere.android.cache.itemOrSaved
import app.lumiere.android.music.Music
import app.lumiere.android.toggleRoom
import app.lumiere.android.ui.Idle
import app.lumiere.android.ui.Question
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is done with a title sent here. */
internal enum class Welcome {
    Play,
    /** Something is on: whoever is watching it decides. */
    AskFirst,
    /** It is private and the room is shut. It is never named. */
    AskForRoom;

    companion object {
        fun of(isPrivate: Boolean, roomOpen: Boolean, busy: Boolean): Welcome = when {
            isPrivate && !roomOpen -> AskForRoom
            busy -> AskFirst
            else -> Play
        }
    }
}

/** "the phone", or its own name where its kind isn't known. */
internal fun theDevice(kind: String, name: String): String = when (kind) { "phone" -> "the phone"; "tv" -> "the TV"; "headset" -> "the headset"; else -> name.ifBlank { "another device" } }

internal val thisKind: String get() = if (Flavor.quest) "headset" else if (Flavor.phone) "phone" else "tv"

/** Waits, while the app is on screen, for what another of your devices sends here to go on with, and takes it up. */
internal class Arrivals(private val state: AppState, private val activity: Activity) {

    suspend fun follow(server: Server) {
        var seen: String? = null
        var failures = 0
        while (true) {
            tryTo { server.arrival(thisKind, seen)?.let { if (welcome(server, it)) seen = it.id else error("the title didn't come") } }
                .onSuccess { failures = 0 }
                .onFailure {
                    // A server from before this, which won't learn it while the app is open.
                    if ((it as? ServerError)?.code == 404) return
                    delay(1000L shl (++failures).coerceAtMost(6))
                }
        }
    }

    /** False when the title can't be asked for just now: it is sent again. */
    private suspend fun welcome(server: Server, sent: Arrival): Boolean {
        val item = tryTo { state.itemOrSaved(sent.item) }.getOrNull() ?: return false
        val from = theDevice(sent.kind, sent.from)
        val welcome = Welcome.of(item.libraryId == null || state.isPrivate(item.libraryId), state.roomOpen, state.top is Screen.Player || Music.isPlaying)
        Diagnostics.note("sent here from ${sent.kind.ifEmpty { "a device" }}: $welcome")
        Idle.poke()
        val no = { tell(server, sent, false) }
        when (welcome) {
            Welcome.Play -> play(server, sent, item)
            Welcome.AskFirst -> state.question = Question("Go on with ${item.heading} here?", "It comes from $from. What is playing here stops, and its place is kept.", "Go On", isLoss = false, no) { play(server, sent, item) }
            Welcome.AskForRoom -> state.question = Question("Go on here with what $from was playing?", "It is in the private room, which opens first.", "Open the Room", isLoss = false, no) {
                state.tab(Screen.Home)
                state.toggleRoom(activity) { play(server, sent, item) }
            }
        }
        return true
    }

    private fun play(server: Server, sent: Arrival, item: Item) {
        tell(server, sent, true)
        // The film that is on goes, its place kept, and the page it was opened from stays.
        if (state.top is Screen.Player) state.pop()
        state.push(Screen.Player(item.id, sent.position))
    }

    private fun tell(server: Server, sent: Arrival, taken: Boolean) { state.scope.launch { tryTo { server.answer(sent, taken) } } }
}
