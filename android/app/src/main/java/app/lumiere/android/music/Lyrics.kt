package app.lumiere.android.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.Item
import app.lumiere.android.api.LyricLine
import app.lumiere.android.api.Server
import app.lumiere.android.api.currentLyric
import app.lumiere.android.api.inWords
import app.lumiere.android.api.lyrics
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Palette

/** A song's lyrics as far as they are known; null while they are asked for. */
sealed interface Lyrics {
    /** Why there are none to show. */
    data class None(val why: String) : Lyrics
    data class Lines(val lines: List<LyricLine>) : Lyrics {
        val synced get() = lines.first().start != null
        /** The line being sung now. */
        val sung: Int? get() = if (synced) currentLyric(lines, Music.position) else null
    }
}

@Composable
fun lyricsOf(song: Item, server: Server?): Lyrics? = produceState<Lyrics?>(null, song.id) {
    value = null
    value = if (server == null || song.onPhone) Lyrics.None("No lyrics for this song.")
    else tryTo { server.lyrics(song.id) }.fold(
        { lines -> lines?.let(Lyrics::Lines) ?: Lyrics.None("No lyrics for this song. A .lrc file with its name, beside it on the Mac, is shown here in time with the music.") },
        { Lyrics.None(it.inWords()) })
}.value

/** Synced lyrics follow the song: the line being sung is lit and kept in view, and a tap on any goes to it. */
@Composable
internal fun LyricsList(lyrics: Lyrics?) {
    if (lyrics is Lyrics.None) Text(lyrics.why, style = MaterialTheme.typography.bodyMedium)
    if (lyrics !is Lyrics.Lines) return
    val sung = lyrics.sung
    val list = rememberLazyListState()
    LaunchedEffect(sung) { sung?.let { list.animateScrollToItem((it - 2).coerceAtLeast(0)) } }
    LazyColumn(state = list, contentPadding = PaddingValues(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(if (lyrics.synced) 14.dp else 4.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val lit = i == sung
            val alpha by animateFloatAsState(if (!lyrics.synced || lit) 1f else 0.45f, label = "lyric")
            Text(line.text.ifEmpty { "♪" },
                fontSize = if (lyrics.synced) 22.sp else 15.sp, fontWeight = if (lyrics.synced) FontWeight.Bold else FontWeight.Normal,
                color = if (lit) Palette.textPrimary else Palette.textSecondary,
                modifier = Modifier.alpha(alpha).fillMaxWidth().clickable(enabled = line.start != null) { line.start?.let(Music::seek) })
        }
    }
}
