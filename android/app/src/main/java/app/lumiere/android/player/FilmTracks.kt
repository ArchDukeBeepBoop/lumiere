package app.lumiere.android.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.tv.Languages

/** The sound and subtitles a file holds, and which of them play. What is chosen is remembered for the show. */
internal class FilmTracks(private val player: ExoPlayer, private val prefs: Prefs) {
    private var held by mutableStateOf(Tracks.EMPTY)
    private var known = false

    fun audio(): List<TrackChoice> = held.choices(C.TRACK_TYPE_AUDIO)
    fun subtitles(): List<TrackChoice> = held.choices(C.TRACK_TYPE_TEXT)

    fun found(now: Tracks, item: Item?) {
        held = now
        if (now.isEmpty || known) return
        known = true
        chooseRemembered(item)
    }

    fun chooseAudio(choice: TrackChoice, item: Item?) {
        player.choose(C.TRACK_TYPE_AUDIO, choice)
        item?.let { prefs.rememberTracks(Languages.key(it), audio = choice.language) }
    }

    /** Null for none. */
    fun chooseSubtitles(choice: TrackChoice?, item: Item?) {
        player.choose(C.TRACK_TYPE_TEXT, choice)
        item?.let { prefs.rememberTracks(Languages.key(it), text = if (choice == null) Prefs.NO_SUBTITLES else choice.language ?: Prefs.UNNAMED) }
    }

    /** The show's own audio and subtitles, once the file's tracks are known. */
    private fun chooseRemembered(item: Item?) {
        val (audio, text) = item?.let { prefs.tracksFor(Languages.key(it)) } ?: (null to null)
        audio?.let { lang -> audio().firstOrNull { it.language == lang } }?.let { player.choose(C.TRACK_TYPE_AUDIO, it) }
        if (text == Prefs.NO_SUBTITLES) return player.choose(C.TRACK_TYPE_TEXT, null)
        val all = subtitles()
        val meant = if (text == null) SubtitlePick.better(all, all.firstOrNull { it.selected }, { it.label }, { it.language })
            else SubtitlePick.full(all.filter { (it.language ?: Prefs.UNNAMED) == text }) { it.label }
        meant?.let { player.choose(C.TRACK_TYPE_TEXT, it) }
    }
}
