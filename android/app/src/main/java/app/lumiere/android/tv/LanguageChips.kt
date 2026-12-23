package app.lumiere.android.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.languageName
import app.lumiere.android.ui.TvPill

/** The languages a title plays in. A choice is kept for the show, or for a film by itself, and the player starts in it. */
object Languages {
    /** What a choice is kept under. */
    fun key(item: Item): String = item.seriesId ?: item.id

    /** The languages of [type] ("Audio", "Subtitle"), each once, in the file's order. */
    fun of(streams: List<MediaStream>, type: String): List<String> = streams.filter { it.type == type }.mapNotNull { it.language }.distinct()

    /** The one [chosen], or the file's own. */
    fun audioLabel(chosen: String?, streams: List<MediaStream>): String? =
        (named(chosen) ?: streams.firstOrNull { it.type == "Audio" && it.isDefault }?.language ?: of(streams, "Audio").firstOrNull())?.let(::languageName)

    fun subtitleLabel(chosen: String?): String = when (val language = named(chosen)) {
        null -> "Subtitles"
        Prefs.NO_SUBTITLES -> "Subtitles off"
        else -> "${languageName(language)} subtitles"
    }

    private fun named(chosen: String?): String? = chosen?.takeIf { it != Prefs.UNNAMED }
}

/** What will be heard and read. Each opens its list, which [choose] draws over the page. */
@Composable
internal fun LanguageChips(prefs: Prefs, item: Item, streams: List<MediaStream>, modifier: Modifier, choose: (@Composable () -> Unit) -> Unit, close: () -> Unit) {
    var changes by remember { mutableIntStateOf(0) }
    val key = Languages.key(item)
    val (audio, text) = remember(key, changes) { prefs.tracksFor(key) ?: (null to null) }
    Row(modifier, Arrangement.spacedBy(8.dp)) {
        Languages.audioLabel(audio, streams)?.let {
            TvPill({
                choose {
                    val all = Languages.of(streams, "Audio")
                    TvChooser("Audio", all.map(::languageName), audio?.let(::languageName), allLabel = null, onPick = { name ->
                        prefs.rememberTracks(key, audio = all.first { languageName(it) == name }); changes++
                    }, onClose = close)
                }
            }, selected = true) { Text("♪  $it") }
        }
        TvPill({
            choose {
                val all = Languages.of(streams, "Subtitle")
                TvChooser("Subtitles", all.map(::languageName), if (text == Prefs.NO_SUBTITLES) null else text?.let(::languageName).orEmpty(), allLabel = "Off", onPick = { name ->
                    prefs.rememberTracks(key, text = all.firstOrNull { languageName(it) == name } ?: Prefs.NO_SUBTITLES); changes++
                }, onClose = close)
            }
        }, selected = true) { Text("CC  ${Languages.subtitleLabel(text)}") }
    }
}
