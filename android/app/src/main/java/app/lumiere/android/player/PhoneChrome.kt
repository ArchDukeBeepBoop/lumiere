package app.lumiere.android.player

import android.app.Activity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.ui.IosCaption
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.iosClick

/**
 * The phone's controls, as the iPhone's player has them: close and picture in picture at the top left, subtitles and speed
 * at the top right, back ten, play and forward ten in the middle, and at the foot the title over a bar that thickens under the finger.
 */
@Composable
internal fun PhoneChrome(film: Film, transport: Transport) {
    val activity = LocalContext.current as? Activity
    val item = film.item
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.5f), 0.22f to Color.Transparent, 0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f)))) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 12.dp)) {
            Capsule(Modifier.align(Alignment.TopStart)) {
                Glyph(Icons.Default.Close, "Close") { film.leave() }
                Glyph(Icons.Default.PictureInPictureAlt, "Picture in picture") { activity?.let(PictureInPicture::enter) }
            }
            Capsule(Modifier.align(Alignment.TopEnd)) {
                Glyph(Icons.Default.Subtitles, "Audio and subtitles") { film.over = Over.TrackSheet }
                Glyph(Icons.Default.Speed, "Speed, picture and sound") { film.over = Over.Options }
            }
            if (film.loaded) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(54.dp), verticalAlignment = Alignment.CenterVertically) {
                val playing = transport.playing
                Plain(Icons.Default.Replay10, "Back ten seconds", 40) { transport.skip(-10); transport.touch() }
                Box {
                    Plain(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", 62) { transport.toggle(); transport.touch() }
                    if (film.waiting) CircularProgressIndicator(Modifier.matchParentSize(), color = Color.White, strokeWidth = 3.dp)
                }
                Plain(Icons.Default.Forward10, "Forward ten seconds", 40) { transport.skip(10); transport.touch() }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        if (item?.isEpisode == true) IosCaption(listOfNotNull(item.seriesName, item.episodeLabel).joinToString(" · "), color = Color.White.copy(alpha = 0.7f))
                        Text(item?.name.orEmpty(), style = IosType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item?.isEpisode == true || film.next != null) Capsule {
                        if (item?.isEpisode == true) Glyph(Icons.AutoMirrored.Filled.PlaylistPlay, "Episodes") { film.over = Over.Episodes }
                        film.next?.let { next -> Glyph(Icons.Default.SkipNext, "Next episode") { film.open(next.id, 0.0) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Bar(item, transport)
            }
        }
    }
}

/** Tap to jump, drag to scrub: the time under it is the finger's. */
@Composable
private fun Bar(item: Item?, transport: Transport) {
    val duration = transport.duration
    val shown = transport.scrubbing ?: transport.position
    val thick by animateFloatAsState(if (transport.scrubbing != null) 10f else 5f, label = "thick")
    Column {
        Box(Modifier.fillMaxWidth().height(26.dp)
            .pointerInput(duration) { if (duration > 0) detectTapGestures { transport.seek((it.x / size.width).coerceIn(0f, 1f) * duration.toDouble()); transport.touch() } }
            .pointerInput(duration) {
                fun aim(x: Float) { transport.scrubbing = (x / size.width).coerceIn(0f, 1f) * duration }
                if (duration > 0) detectHorizontalDragGestures(onDragStart = { aim(it.x) }, onDragCancel = { transport.scrubbing = null },
                    onDragEnd = { transport.scrubbing?.let { transport.seek(it.toDouble()) }; transport.touch() }) { change, _ -> aim(change.position.x) }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(thick.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(if (duration > 0) (shown / duration).coerceIn(0f, 1f) else 0f).height(thick.dp).background(Color.White))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(clock(shown.toDouble()), style = IosType.caption, color = Color.White.copy(alpha = 0.75f))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                chapterAt(item, shown)?.let { Text(it, style = IosType.caption, color = Color.White.copy(alpha = 0.6f), maxLines = 1) }
            }
            if (duration > 0) Text(clockLeft((duration - shown).toDouble()), style = IosType.caption, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun Capsule(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Glyph(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(50)).iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Plain(icon: ImageVector, label: String, size: Int, onClick: () -> Unit) {
    Box(Modifier.size((size + 22).dp).clip(RoundedCornerShape(50)).iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}
