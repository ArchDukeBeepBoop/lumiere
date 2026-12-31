package app.lumiere.android.music

import androidx.media3.common.Player
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.MusicStation
import app.lumiere.android.api.loudness
import app.lumiere.android.api.radio
import app.lumiere.android.api.tryTo
import app.lumiere.android.appScope
import kotlin.math.pow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** How much of one playing of a song has been heard. Half of it, or four minutes, is a play; a jump along the bar is not listening. */
internal class Heard {
    private var seconds = 0.0
    private var last: Double? = null
    private var counted = false

    /** Told where the song is several times a second. True the once that it becomes a play. */
    fun tick(at: Double, duration: Double): Boolean {
        val before = last
        last = at
        if (before != null && at > before && at - before < 2) seconds += at - before
        if (counted || duration <= 0 || seconds < minOf(duration / 2, 240.0)) return false
        counted = true
        return true
    }
}

internal object Loudness {
    /** The level the music services play at, in LUFS. */
    private const val TARGET = -14.0

    /** Only ever down: turned up, a quiet song would clip. One not measured is left alone. */
    fun gain(lufs: Double?): Float = if (lufs == null || lufs <= TARGET) 1f else 10.0.pow((TARGET - lufs) / 20).toFloat()
}

/** What happens around a song: its level, whether it counts as played, and what follows the last one. The rules are the Mac's. */
internal object Listening {
    private val scope = MainScope()
    private val gains = mutableMapOf<String, Float>()
    private var heard = Heard()
    private var extending = false

    /** Another song, or the same one again. */
    fun changed(prefs: Prefs) {
        heard = Heard()
        if (prefs.musicEvensVolume) level() else Music.player?.volume = 1f
        if (prefs.musicKeepsPlaying) extend()
    }

    fun tick(prefs: Prefs) {
        if (!heard.tick(Music.position, Music.duration) || !prefs.countsMusicPlays) return
        val song = Music.current?.takeIf { !it.onPhone } ?: return
        val server = Music.server ?: return
        // Quiet when it fails: a count missed only nudges a ranking.
        appScope.launch { tryTo { server.setPlayed(song.id, true) } }
    }

    /** The song on is turned down to the level of the rest, and the next one asked about meanwhile, so that its own is known in time. */
    private fun level() {
        val on = Music.current ?: return
        val server = Music.server ?: return
        Music.player?.volume = gains[on.id] ?: 1f
        val next = Music.queue.songs.getOrNull(Music.queue.at + 1)
        scope.launch {
            for (song in listOfNotNull(on, next)) {
                if (song.onPhone || song.id in gains) continue
                val gain = Loudness.gain(server.loudness(song.id) ?: continue)
                gains[song.id] = gain
                // Only in its first moments: a level that moves halfway through is worse than a loud song.
                if (Music.current?.id == song.id && Music.position < 5) Music.player?.volume = gain
            }
        }
    }

    /** Songs that go with this one, once it is the last but one. */
    private fun extend() {
        val queue = Music.queue
        val on = queue.current ?: return
        val server = Music.server ?: return
        val library = on.libraryId ?: return
        if (extending || on.onPhone || Music.repeat != Player.REPEAT_MODE_OFF || queue.at < queue.songs.size - 2) return
        extending = true
        scope.launch {
            val more = tryTo { server.radio(library, MusicStation.Like(on.id), queue.songs.map { it.id }, 25) }.getOrDefault(emptyList())
            extending = false
            // The queue may be another by now.
            if (Music.queue.songs.map(Item::id) == queue.songs.map(Item::id)) Music.append(more)
        }
    }
}
