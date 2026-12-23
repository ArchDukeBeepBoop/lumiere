package app.lumiere.android.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.player.SubtitleStyle
import app.lumiere.android.ui.Palette
import coil.compose.AsyncImage

/** What the choice the remote is on would look like, on one of the library's own pictures. [key]: the preference being chosen, and [choice] what it would be. */
@Composable
internal fun Shown(state: AppState, sample: Sample, key: String?, choice: Int) {
    val p = state.settings
    val server = state.server ?: return
    val picture = remember { state.visible(state.saverPool).firstOrNull { it.backdropTag != null } }
    Box(Modifier.fillMaxWidth(0.5f).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black), Alignment.BottomCenter) {
        picture?.let { AsyncImage(server.imageUrl(it.id, "Backdrop", it.backdropTag, 640), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        when (sample) {
            Sample.Tone -> Box(Modifier.fillMaxSize().background(Palette.tone(choice)))
            Sample.Subtitles -> SubtitleStyle.Sample(if (key == "subtitleSize") choice else p.subtitleSize, if (key == "subtitleStyle") choice else p.subtitleStyle,
                Modifier.padding(bottom = 14.dp), scale = 0.5f)
        }
    }
}
