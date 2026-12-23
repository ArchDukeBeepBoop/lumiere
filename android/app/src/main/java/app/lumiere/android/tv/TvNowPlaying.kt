package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.lumiere.android.AppState
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.Lyrics
import app.lumiere.android.music.Music
import app.lumiere.android.music.PlayPause
import app.lumiere.android.music.cover
import app.lumiere.android.music.lyricsOf
import app.lumiere.android.ui.LIconButton
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.pillTint
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val faint = Color.White.copy(alpha = 0.7f)

/**
 * The song on, on a TV: its cover, the time and the controls on the left, its lyrics or what plays next on the right. Down
 * gives the lyrics the whole screen, to sing along to, and any key brings the rest back.
 */
@Composable
fun TvNowPlayingScreen(state: AppState) {
    val song = Music.current ?: run {
        Box(Modifier.fillMaxSize().background(Palette.canvas), contentAlignment = Alignment.Center) {
            Text("Nothing playing", style = MaterialTheme.typography.titleLarge)
        }
        return
    }
    val lyrics = lyricsOf(song, state.server)
    val lines = lyrics as? Lyrics.Lines
    var upNext by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    // The next song may have none to fill the screen with.
    val lyricsOnly = asked && lines != null
    val play = remember { FocusRequester() }
    val whole = remember { FocusRequester() }
    LaunchedEffect(lyricsOnly) { delay(80); runCatching { (if (lyricsOnly) whole else play).requestFocus() } }
    val art = cover(song, state.server, 720)

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.35f))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
        val side = (maxHeight * 0.52f).coerceAtMost(maxWidth * 0.3f)
        val height = maxHeight
        Row(Modifier.fillMaxSize().focusRequester(whole).focusable(lyricsOnly).onPreviewKeyEvent { e ->
            val key = e.nativeKeyEvent
            when {
                key.action != KeyEvent.ACTION_DOWN -> false
                lyricsOnly -> { asked = false; true }
                key.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !upNext && lines != null -> { asked = true; true }
                else -> false
            }
        }.padding(horizontal = 64.dp, vertical = 40.dp), horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!lyricsOnly) Column(Modifier.width(side + 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AlbumArt(art, Modifier.size(side), 10.dp, song.album, open = true)
                Spacer(Modifier.height(6.dp))
                Text(song.name, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(song.artistLine.ifEmpty { null }, song.album).joinToString(" · "), fontSize = 16.sp, color = faint, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Elapsed()
                Controls(play) { Music.stop(); state.pop() }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvPill({ upNext = false }, selected = !upNext) { Text("Lyrics") }
                    TvPill({ upNext = true }, selected = upNext) { Text("Up Next") }
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (lines != null && !upNext) Sung(lines, height)
                else UpNext((lyrics as? Lyrics.None)?.why?.takeIf { !upNext })
            }
        }
    }
}

@Composable
private fun Elapsed() {
    LinearProgressIndicator({ if (Music.duration > 0) (Music.position / Music.duration).toFloat() else 0f }, Modifier.fillMaxWidth().padding(top = 6.dp),
        color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock(Music.position), fontSize = 13.sp, color = faint)
        Text(clockLeft(Music.duration - Music.position), fontSize = 13.sp, color = faint)
    }
}

@Composable
private fun Controls(play: FocusRequester, onStop: () -> Unit) {
    @Composable
    fun Key(icon: ImageVector, label: String, tint: Color = Color.White, size: Dp = 32.dp, modifier: Modifier = Modifier, press: () -> Unit) =
        LIconButton(press, modifier) { Icon(icon, label, tint = pillTint(tint), modifier = Modifier.size(size)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Key(Icons.Default.Shuffle, "Shuffle", if (Music.shuffle) Palette.accent else faint, 24.dp, press = Music::toggleShuffle)
        Key(Icons.Default.SkipPrevious, "Previous", press = Music::previous)
        Key(PlayPause.icon, PlayPause.word, size = 42.dp,
            modifier = Modifier.size(64.dp).focusRequester(play), press = Music::toggle)
        Key(Icons.Default.SkipNext, "Next", press = Music::next)
        Key(Icons.Default.Stop, "Stop", size = 24.dp, press = onStop)
        Key(if (Music.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
            if (Music.repeat != Player.REPEAT_MODE_OFF) Palette.accent else faint, 24.dp, press = Music::cycleRepeat)
    }
}

/** The line being sung is held a third of the way down, with those already sung faintest. */
@Composable
private fun Sung(lyrics: Lyrics.Lines, height: Dp) {
    val sung = lyrics.sung
    val list = rememberLazyListState()
    LaunchedEffect(sung) { sung?.let { list.animateScrollToItem(it) } }
    LazyColumn(Modifier.fillMaxHeight(), state = list, userScrollEnabled = false,
        contentPadding = PaddingValues(top = height * 0.3f, bottom = height * 0.6f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val lit = !lyrics.synced || i == sung
            val alpha by animateFloatAsState(if (lit) 1f else if (sung != null && i < sung) 0.25f else 0.4f, label = "lyric")
            Text(line.text.ifEmpty { "♪" }, fontSize = if (lyrics.synced) 34.sp else 24.sp, lineHeight = if (lyrics.synced) 42.sp else 32.sp,
                fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.alpha(alpha).fillMaxWidth())
        }
    }
}

/** What plays next. OK goes to a song. [why]: the reason this stands where the lyrics would. */
@Composable
private fun UpNext(why: String?) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        why?.let { Text(it, fontSize = 15.sp, color = faint, modifier = Modifier.padding(bottom = 6.dp)) }
        Text("Up Next", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        val from = Music.queue.at + 1
        val rest = Music.queue.songs.drop(from)
        if (rest.isEmpty()) Text("This is the last song.", fontSize = 15.sp, color = faint)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(rest) { i, song ->
                TvPill({ Music.jump(from + i) }, Modifier.fillMaxWidth()) {
                    Column {
                        Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (song.artistLine.isNotEmpty()) Text(song.artistLine, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}
