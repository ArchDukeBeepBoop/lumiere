package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.musicLibrary
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.music.Lyrics
import app.lumiere.android.music.Music
import app.lumiere.android.music.OnTheDeck
import app.lumiere.android.music.PlayPause
import app.lumiere.android.music.SingAlong
import app.lumiere.android.music.Sung
import app.lumiere.android.music.WITH_RECORD
import app.lumiere.android.music.coverColour
import app.lumiere.android.music.goOnLike
import app.lumiere.android.music.lyricsOf
import app.lumiere.android.music.openArtistOf
import app.lumiere.android.music.toneOf
import app.lumiere.android.star
import app.lumiere.android.ui.LIconButton
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.pillTint
import kotlinx.coroutines.delay

private val faint = Color.White.copy(alpha = 0.7f)

/** What stands at the right of the player. */
private enum class Beside(val label: String) { Lyrics("Lyrics"), UpNext("Up Next"), More("More") }

/**
 * The song on, on a TV: its record playing, the time and the controls on the left, and on the right its lyrics, what plays next
 * or what else can be done with it. Down past the controls gives the lyrics the whole screen, to sing along to.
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
    var beside by remember { mutableStateOf(Beside.Lyrics) }
    var asked by remember { mutableStateOf(false) }
    val along = remember(song.id) { SingAlong() }
    // The next song may have none to fill the screen with.
    val lyricsOnly = asked && lines != null
    val play = remember { FocusRequester() }
    val whole = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    BackHandler(lyricsOnly) { asked = false }
    LaunchedEffect(lyricsOnly) { along.letGo(); delay(80); runCatching { (if (lyricsOnly) whole else play).requestFocus() } }
    val colour = coverColour(song, state.server)

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).background(toneOf(colour))) {
        val side = minOf(maxHeight * 0.4f, maxWidth * 0.26f)
        val height = maxHeight
        Row(Modifier.fillMaxSize().focusRequester(whole).focusable(lyricsOnly).onPreviewKeyEvent { e ->
            val key = e.nativeKeyEvent
            // Back is the handler's: its release would go on to close the page as well.
            if (!lyricsOnly || lines == null || key.keyCode == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
            if (key.action == KeyEvent.ACTION_DOWN && !along.take(key.keyCode, lines, Music::seek, Music::toggle)) asked = false
            true
        }.onKeyEvent { e ->
            // Only past the last of the controls: Up Next and More are under them, and have to be reached as well.
            val down = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
            if (!down || beside != Beside.Lyrics || lines == null) return@onKeyEvent false
            if (!focus.moveFocus(FocusDirection.Down)) asked = true
            true
        }.padding(horizontal = 64.dp, vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!lyricsOnly) Column(Modifier.width(maxOf(side * WITH_RECORD, 320.dp)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OnTheDeck(song, state.server, side, colour)
                Column(Modifier.padding(top = 4.dp)) {
                    Text(song.name, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(song.artistLine.ifEmpty { null }, song.album).joinToString(" · "), fontSize = 16.sp, color = faint, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Elapsed()
                Controls(play) { Music.stop(); state.pop() }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Beside.entries.forEach { b -> TvPill({ if (b == Beside.Lyrics && beside == b && lines != null) asked = true; beside = b }, selected = beside == b) { Text(b.label) } }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                when {
                    lines != null && beside == Beside.Lyrics || lyricsOnly -> lines?.let { Sung(it, height, along) }
                    beside == Beside.More -> More(state, song)
                    else -> UpNext((lyrics as? Lyrics.None)?.why?.takeIf { beside == Beside.Lyrics })
                }
            }
        }
    }
}

/** How far one press of Left or Right goes along the song, in seconds. */
private const val STEP = 10.0

/** The song's time. With the remote on it, Left and Right go along the song and OK pauses it. */
@Composable
private fun Elapsed() {
    var on by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.onKeyEvent { e ->
        val key = e.nativeKeyEvent
        val by = when (key.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -STEP; KeyEvent.KEYCODE_DPAD_RIGHT -> STEP; else -> 0.0 }
        if (by != 0.0 && key.action == KeyEvent.ACTION_DOWN) Music.seek((Music.position + by).coerceIn(0.0, (Music.duration - 1).coerceAtLeast(0.0)))
        by != 0.0
    }.clickable(null, null, onClickLabel = PlayPause.word, onClick = Music::toggle).padding(vertical = 4.dp), Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val thick = (if (on) 7.dp else 4.dp).toPx()
            val at = if (Music.duration > 0) (Music.position / Music.duration).toFloat().coerceIn(0f, 1f) * size.width else 0f
            fun line(to: Float, colour: Color) = drawLine(colour, Offset(thick / 2, center.y), Offset(to.coerceIn(thick / 2, size.width - thick / 2), center.y), thick, StrokeCap.Round)
            line(size.width, Color.White.copy(alpha = 0.25f))
            line(at, Color.White)
            if (on) drawCircle(Color.White, 7.dp.toPx(), Offset(at.coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), center.y))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(Music.position), fontSize = 13.sp, color = faint)
            Text(clockLeft(Music.duration - Music.position), fontSize = 13.sp, color = faint)
        }
    }
}

@Composable
private fun Controls(play: FocusRequester, onClose: () -> Unit) {
    @Composable
    fun Key(icon: ImageVector, label: String, tint: Color = Color.White, size: Dp = 32.dp, modifier: Modifier = Modifier, press: () -> Unit) =
        LIconButton(press, modifier) { Icon(icon, label, tint = pillTint(tint), modifier = Modifier.size(size)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Key(Icons.Default.Shuffle, "Shuffle", if (Music.shuffle) Palette.accent else faint, 24.dp, press = Music::toggleShuffle)
        Key(Icons.Default.SkipPrevious, "Previous", press = Music::previous)
        Key(PlayPause.icon, PlayPause.word, size = 42.dp,
            modifier = Modifier.size(64.dp).focusRequester(play), press = Music::toggle)
        Key(Icons.Default.SkipNext, "Next", press = Music::next)
        Key(if (Music.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
            if (Music.repeat != Player.REPEAT_MODE_OFF) Palette.accent else faint, 24.dp, press = Music::cycleRepeat)
        Key(Icons.Default.Close, "Close the player", size = 24.dp, press = onClose)
    }
}

/** What else can be done with the song that is on. */
@Composable
private fun More(state: AppState, song: Item) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
    var starred by remember(song.id) { mutableStateOf(song.favorite) }
    @Composable
    fun Way(label: String, go: () -> Unit) = TvPill(go, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(label, style = MaterialTheme.typography.titleMedium) }
    val library = song.libraryId ?: state.musicLibrary?.id
    if (!song.onPhone) {
        Way(if (starred) "Remove from Favourites" else "Add to Favourites") { state.act { state.star(song, !starred); starred = !starred } }
        if (library != null) Way("Go On with Songs Like This") { state.act { state.goOnLike(song, library) } }
        song.albumId?.let { album -> Way("Go to the Album") { state.push(Screen.Album(album)) } }
        if (library != null && song.artistLine.isNotEmpty()) Way("Go to ${song.albumArtist ?: song.artists.first()}") { state.act { state.openArtistOf(song, library) } }
    }
    Column(Modifier.padding(start = 18.dp, top = 14.dp), Arrangement.spacedBy(6.dp)) { SleepChoices() }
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
