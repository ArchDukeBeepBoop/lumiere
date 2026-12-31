package app.lumiere.android.player

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.iosClick

/**
 * The phone's controls, in the plain manner of the Mac's: what plays at the top, one Play button in the picture, and at the
 * foot the bar with a single row under it. Ten seconds either way is two taps on that side of the picture.
 */
@Composable
internal fun PhoneChrome(film: Film, transport: Transport) {
    val item = film.item
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.55f), 0.24f to Color.Transparent, 0.58f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)))) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Icons.Default.Close, "Close") { film.leave() }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(item?.heading.orEmpty(), style = IosType.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item?.episodeLine?.let { Text(it, style = IosType.caption, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (film.handOn.devices.isNotEmpty()) Glyph(Marks.screen, "Continue on another device") { film.over = Over.Devices }
            }
            if (film.loaded) Box(Modifier.align(Alignment.Center)) {
                val playing = transport.playing
                Box(Modifier.size(84.dp).clip(RoundedCornerShape(50)).iosClick { transport.toggle(); transport.touch() }, contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(62.dp), tint = Color.White)
                }
                if (film.waiting) CircularProgressIndicator(Modifier.matchParentSize(), color = Color.White, strokeWidth = 3.dp)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Bar(item, transport)
                Under(film, transport)
            }
        }
    }
}

/** The one row under the bar: the time, then what there is to press. */
@Composable
private fun Under(film: Film, transport: Transport) {
    val activity = LocalActivity.current
    val shown = transport.scrubbing ?: transport.position
    val text = film.subtitles()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(shown.toDouble()) + if (transport.duration > 0) " / ${clock(transport.duration.toDouble())}" else "", style = IosType.caption.copy(fontFeatureSettings = "tnum"), color = Color.White, maxLines = 1)
        Text(chapterAt(film.item, shown)?.let { " · $it" }.orEmpty(), Modifier.weight(1f), style = IosType.caption, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        film.next?.let { next -> Glyph(Icons.Default.SkipNext, "Next") { film.open(next.id, 0.0) } }
        if (film.item?.isEpisode == true) Glyph(Icons.AutoMirrored.Filled.PlaylistPlay, "Episodes") { film.over = Over.Episodes }
        if (text.isNotEmpty()) {
            val on = text.any { it.selected }
            Glyph(if (on) Icons.Default.Subtitles else Icons.Default.SubtitlesOff, if (on) "Turn subtitles off" else "Turn subtitles on") { transport.captions(); transport.touch() }
        }
        Glyph(Icons.Default.Settings, "Settings") { film.over = Over.Options }
        Glyph(Icons.Default.PictureInPictureAlt, "Picture in picture") { activity?.let(PictureInPicture::enter) }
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
            Box(Modifier.fillMaxWidth().height(thick.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f)).drawWithContent {
                drawContent()
                // A gap where each chapter begins.
                if (duration > 0) item?.chapters?.filter { it.startSeconds > 1 }?.forEach { c ->
                    drawRect(Color.Black.copy(alpha = 0.55f), Offset(size.width * (c.startSeconds.toFloat() / duration), 0f), Size(2.dp.toPx(), size.height))
                }
            }) {
                Box(Modifier.fillMaxWidth(if (duration > 0) (shown / duration).coerceIn(0f, 1f) else 0f).height(thick.dp).background(Palette.accent))
            }
        }
    }
}

@Composable
private fun Glyph(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(50)).iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}
