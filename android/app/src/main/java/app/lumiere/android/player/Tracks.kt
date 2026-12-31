package app.lumiere.android.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import app.lumiere.android.api.languageCode
import app.lumiere.android.api.languageName
import app.lumiere.android.handoff.called

/** One audio or subtitle track to choose, named for people rather than codecs. */
internal data class TrackChoice(val group: Tracks.Group, val index: Int, val label: String, val language: String?, val selected: Boolean)

/** The tracks of a kind that this device can play. */
internal fun Tracks.choices(type: Int): List<TrackChoice> = groups.filter { it.type == type }.flatMap { group ->
    (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
        val format = group.getTrackFormat(i)
        TrackChoice(group, i, describe(format), languageCode(format.language), group.isTrackSelected(i))
    }
}

private fun describe(f: Format): String = trackName(languageCode(f.language), f.label, f.channelCount, f.selectionFlags and C.SELECTION_FLAG_FORCED != 0)

/** "English · Commentary · 5.1": the [language], unless the track's own [title] begins with it, then what sets the track apart. */
internal fun trackName(language: String?, title: String?, channels: Int, forced: Boolean): String {
    val own = ownTitle(title, language)
    return listOfNotNull(
        language?.let(::languageName)?.takeUnless { own?.startsWith(it, ignoreCase = true) == true }, own,
        when (channels) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }, "Forced".takeIf { forced },
    ).joinToString(" · ").ifEmpty { "Track" }
}

/** What a track is called, where that says more than "ENG". */
internal fun ownTitle(title: String?, language: String?): String? = title?.takeIf { it.isNotBlank() && languageCode(it) != language }

/** Plays [choice], or nothing of its [type]. */
internal fun Player.choose(type: Int, choice: TrackChoice?) {
    val parameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, choice == null)
    choice?.let { parameters.setOverrideForType(TrackSelectionOverride(it.group.mediaTrackGroup, it.index)) }
    trackSelectionParameters = parameters.build()
}

/**
 * A file often has two tracks of subtitles in one language: all of it, and "Signs & Songs", only the words on screen and the
 * lyrics. The full one is the one meant.
 */
object SubtitlePick {
    private val PARTIAL = Regex("sign|song|forced|karaoke|lyric", RegexOption.IGNORE_CASE)

    fun isPartial(label: String): Boolean = PARTIAL.containsMatchIn(label)

    /** The full track among [tracks] of one language, else the first. */
    fun <T> full(tracks: List<T>, label: (T) -> String): T? = tracks.firstOrNull { !isPartial(label(it)) } ?: tracks.firstOrNull()

    /** The full track to change to when [selected] is a partial one and its language has a full one. */
    fun <T> better(tracks: List<T>, selected: T?, label: (T) -> String, language: (T) -> String?): T? {
        if (selected == null || !isPartial(label(selected))) return null
        return tracks.firstOrNull { it != selected && language(it) == language(selected) && !isPartial(label(it)) }
    }
}
