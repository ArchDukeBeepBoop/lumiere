package app.lumiere.android.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Ambient
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.byWhom
import app.lumiere.android.ui.iosClick

/** What the page is given over to. */
private enum class Showing { Cover, Lyrics, Queue }

/**
 * What is playing, on a phone. The page takes the cover's colour, and the cover sinks back a little while paused. Lyrics
 * and the queue each take the page, with the cover small above them. Swiped down, it closes.
 */
@Composable
fun PhoneNowPlaying(state: AppState) {
    val context = LocalContext.current
    val song = Music.current ?: run { Text("Nothing playing", Modifier.statusBarsPadding().padding(24.dp), color = Palette.textSecondary); return }
    var showing by remember { mutableStateOf(Showing.Cover) }
    val art = cover(song, state.server, 900)
    val tint by produceState<Color?>(null, song.albumId ?: song.id) { value = tryTo { Ambient.average(context, cover(song, state.server, 120)) }.getOrNull() }
    val ground = tint?.let { lerp(Color.Black, it, 0.62f) } ?: Palette.surfaceRaised
    val sink by animateFloatAsState(if (Music.isPlaying) 1f else 0.8f, spring(dampingRatio = 0.62f, stiffness = 260f), label = "cover")
    var pulled by remember { mutableFloatStateOf(0f) }

    Box(Modifier.fillMaxSize()
        .graphicsLayer { translationY = pulled.coerceAtLeast(0f) }
        .background(Brush.verticalGradient(listOf(ground, lerp(ground, Color.Black, 0.55f), Color.Black)))
        .then(if (showing == Showing.Cover) Modifier.pointerInput(Unit) {
            detectVerticalDragGestures(onDragEnd = { if (pulled > 260f) state.pop(); pulled = 0f }, onDragCancel = { pulled = 0f }) { _, dy -> pulled += dy }
        } else Modifier)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // The grabber: this page pulls down to close.
            Box(Modifier.padding(top = 8.dp, bottom = 14.dp).width(38.dp).height(5.dp).clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.35f)).iosClick { state.pop() })
            if (showing == Showing.Cover) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AlbumArt(art, Modifier.held(state, song).widthIn(max = minOf(maxWidth, maxHeight)).fillMaxWidth().graphicsLayer { scaleX = sink; scaleY = sink }
                        .shadow((28 * sink).dp, RoundedCornerShape(12.dp)), 12.dp, song.album, open = true)
                }
                Spacer(Modifier.height(22.dp))
                Titles(song, Modifier.held(state, song))
            } else {
                Row(Modifier.fillMaxWidth().held(state, song), verticalAlignment = Alignment.CenterVertically) {
                    AlbumArt(art, Modifier.size(62.dp).shadow(8.dp, RoundedCornerShape(6.dp)), 6.dp, open = true)
                    Spacer(Modifier.width(14.dp))
                    Titles(song, Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp)) {
                    if (showing == Showing.Lyrics) LyricsList(lyricsOf(song, state.server)) else Queue(state)
                }
            }
            Spacer(Modifier.height(18.dp))
            Scrubber()
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                Control(Icons.Default.SkipPrevious, "Previous", 46, Music::previous)
                Control(PlayPause.icon, PlayPause.word, 66, Music::toggle)
                Control(Icons.Default.SkipNext, "Next", 46, Music::next)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                fun turn(to: Showing) { showing = if (showing == to) Showing.Cover else to }
                Toggle(Icons.Default.FormatQuote, "Lyrics", showing == Showing.Lyrics) { turn(Showing.Lyrics) }
                Toggle(Icons.Default.Shuffle, "Shuffle", Music.shuffle, Music::toggleShuffle)
                Toggle(if (Music.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    "Repeat", Music.repeat != Player.REPEAT_MODE_OFF, Music::cycleRepeat)
                Toggle(Icons.AutoMirrored.Filled.QueueMusic, "Queue", showing == Showing.Queue) { turn(Showing.Queue) }
            }
        }
    }
}

/** The song that is on, held: its menu. */
private fun Modifier.held(state: AppState, song: Item) = pointerInput(song.id) {
    detectTapGestures(onLongPress = { state.hold(song, HeldFrom(queueAt = Music.queue.at)) })
}

@Composable
private fun Titles(song: Item, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(song.name, style = IosType.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(byWhom(song), style = IosType.title.copy(fontWeight = FontWeight.Normal),
            color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Everything in the queue, each but the song that is on with a way up, down and out. */
@Composable
private fun Queue(state: AppState) {
    val queue = Music.queue
    val faint = Color.White.copy(alpha = 0.6f)
    LazyColumn(state = rememberLazyListState(queue.at)) {
        itemsIndexed(queue.songs, key = { i, song -> "$i ${song.id}" }) { i, song ->
            val ways: @Composable RowScope.() -> Unit = {
                IconButton({ Music.move(i, i - 1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Move up", tint = faint) }
                IconButton({ Music.move(i, i + 1) }, enabled = i < queue.songs.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, "Move down", tint = faint) }
                IconButton({ Music.remove(i) }) { Icon(Icons.Default.Close, "Remove", tint = faint) }
            }
            SongRow(state, song, art = true, ways.takeIf { i != queue.at }, HeldFrom(queueAt = i)) { Music.jump(i) }
        }
    }
}

/** The thin bar, which thickens under the finger: the time gone on the left, what is left on the right. */
@Composable
private fun Scrubber() {
    var held by remember { mutableStateOf<Float?>(null) }
    val thick by animateFloatAsState(if (held != null) 9f else 5f, label = "thick")
    val total = Music.duration.coerceAtLeast(1.0)
    val at = held?.toDouble()?.times(total) ?: Music.position
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> Music.seek((o.x / size.width).coerceIn(0f, 1f) * Music.duration) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> held = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { held?.let { Music.seek(it * Music.duration) }; held = null },
                    onDragCancel = { held = null },
                ) { c, _ -> held = (c.position.x / size.width).coerceIn(0f, 1f) }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(thick.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f))) {
                Box(Modifier.fillMaxWidth((at / total).toFloat().coerceIn(0f, 1f)).height(thick.dp)
                    .background(Color.White.copy(alpha = if (held != null) 1f else 0.7f)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(clock(at), style = IosType.caption, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.weight(1f))
            Text(clockLeft(Music.duration - at), style = IosType.caption, color = Color.White.copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun Control(icon: ImageVector, label: String, size: Int, onClick: () -> Unit) {
    Box(Modifier.size((size + 16).dp).clip(RoundedCornerShape(50)).iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Color.White.copy(alpha = 0.2f) else Color.Transparent)
        .iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (on) Color.White else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(24.dp))
    }
}
