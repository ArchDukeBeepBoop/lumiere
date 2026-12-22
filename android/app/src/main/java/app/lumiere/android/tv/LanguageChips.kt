package app.lumiere.android.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.ui.TvPill

/**
 * The languages a title will play in, as the Mac's two chips under Play — "Japanese" and
 * "English subtitles". A choice is remembered for the show (a film, for itself), so the
 * player starts in it. The words and the lists are pure, so they're tested.
 */
object Languages {
    /** What a title's remembered tracks are filed under: its show, or the film itself. */
    fun key(item: Item): String = item.seriesId ?: item.id

    /** The languages of [type] ("Audio", "Subtitle") in the file's own order, each once; unnamed tracks left out. */
    fun unique(streams: List<MediaStream>, type: String): List<String> =
        streams.filter { it.type == type }.mapNotNull { it.language?.lowercase()?.takeIf { l -> l.isNotBlank() && l != "und" } }.distinct()

    /** "ja" or "jpn" as "Japanese", in the device's language; the code itself where it isn't one. */
    fun name(code: String): String = java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.getDefault())
        .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }?.replaceFirstChar { it.uppercase() } ?: code.uppercase()

    /** The file's own audio: its default track's language, else its first. */
    fun defaultAudio(streams: List<MediaStream>): String? =
        streams.firstOrNull { it.type == "Audio" && it.isDefault }?.language?.lowercase() ?: unique(streams, "Audio").firstOrNull()

    /** The audio chip: what was chosen for the show, else the file's own. */
    fun audioLabel(remembered: String?, streams: List<MediaStream>): String? = (remembered ?: defaultAudio(streams))?.let(::name)

    /** The subtitle chip: "Subtitles off", "English subtitles", or "Subtitles" when none was chosen. */
    fun subtitleLabel(remembered: String?): String = when (remembered) {
        null -> "Subtitles"
        "off" -> "Subtitles off"
        else -> "${name(remembered)} subtitles"
    }
}

/** The two chips; each opens its list (the chooser is the page's, so it lies over everything). */
@Composable
internal fun LanguageChips(audio: String?, subtitles: String, modifier: Modifier, onAudio: () -> Unit, onSubtitles: () -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        audio?.let { TvPill(onAudio, selected = true) { Text("♪  $it") } }
        TvPill(onSubtitles, selected = true) { Text("CC  $subtitles") }
    }
}
