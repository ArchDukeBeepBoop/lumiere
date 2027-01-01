package app.lumiere.android.music

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.byWhom
import app.lumiere.android.ui.iosHold
import kotlin.math.abs
import kotlinx.coroutines.launch

/** The bar along the bottom of a phone while music plays. A tap opens the player, and a swipe off either side stops it. */
@Composable
fun MiniPlayer(state: AppState) {
    val song = Music.current ?: return
    val slide = remember(song.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // On a strip of its own: the page behind showed round its edges.
        Row(Modifier.fillMaxWidth().background(Palette.chrome).padding(8.dp)
            .graphicsLayer { translationX = slide.value; alpha = 1f - abs(slide.value) / size.width.coerceAtLeast(1f) }
            .pointerInput(song.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(slide.value) > size.width * 0.35f) {
                                slide.animateTo(if (slide.value > 0) size.width.toFloat() else -size.width.toFloat())
                                Music.stop()
                            } else slide.animateTo(0f)
                        }
                    },
                    onDragCancel = { scope.launch { slide.animateTo(0f) } },
                ) { change, dx -> change.consume(); scope.launch { slide.snapTo(slide.value + dx) } }
            }
            .clip(RoundedCornerShape(12.dp)).background(Palette.surfaceRaised).iosHold({ state.hold(song, HeldFrom(queueAt = Music.queue.at)) }) { state.push(Screen.NowPlaying) }.padding(8.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(cover(song, state.server, 120), Modifier, 6.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(song.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(byWhom(song), style = IosType.footnote, color = Palette.textSecondary, maxLines = 1)
            }
            IconButton(onClick = Music::toggle) {
                Icon(PlayPause.icon, PlayPause.word, tint = Palette.textPrimary)
            }
            IconButton(onClick = Music::next) { Icon(Icons.Default.SkipNext, "Next", tint = Palette.textPrimary) }
        }
    }
}
