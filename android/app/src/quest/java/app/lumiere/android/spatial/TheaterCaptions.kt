package app.lumiere.android.spatial

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.OpenApp
import app.lumiere.android.player.SubtitleStyle
import app.lumiere.android.player.Theater

/** The film's captions under its screen, on a clear panel. */
@Composable
fun TheaterCaptions() {
    val lines = Theater.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }
    // A Blu-ray's or DVD's subtitles are pictures, with no text.
    val pictures = Theater.cues.filter { it.bitmap != null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            pictures.forEach { cue ->
                val b = cue.bitmap ?: return@forEach
                Image(b.asImageBitmap(), null,
                    Modifier.fillMaxWidth(CaptionStyle.pictureWidth(cue.size)).aspectRatio(b.width.toFloat() / b.height.coerceAtLeast(1)))
            }
            val prefs = OpenApp.state?.settings
            val look = prefs?.subtitleStyle ?: 0
            val size = CaptionStyle.size(prefs?.subtitleSize) * SubtitleStyle.larger(look)
            lines.forEach { line ->
                Text(line, textAlign = TextAlign.Center, color = Color(0xFFF3F4FA),
                    modifier = if (look == 2) Modifier.background(Color.Black.copy(alpha = 0.66f)).padding(horizontal = 10.dp, vertical = 2.dp) else Modifier,
                    style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = FontWeight.Medium,
                        fontFamily = SubtitleStyle.italics.takeIf { look == SubtitleStyle.ITALIC },
                        shadow = when (look) { 0, SubtitleStyle.ITALIC -> Shadow(Color.Black, blurRadius = 8f); 1 -> Shadow(Color.Black, Offset(3f, 3f), 6f); else -> null }))
            }
        }
    }
}

/** Captions at the player's own Subtitles › Size. */
object CaptionStyle {
    val SIZES = listOf(24f, 30f, 36f, 42f)
    fun size(setting: Int?): Float = SIZES[(setting ?: 1).coerceIn(0, SIZES.lastIndex)]

    /**
     * How much of the captions' strip a picture subtitle takes: its own share of the film's width ([cueSize]), the
     * strip being [TheaterGeometry.CAPTIONS_SHARE] of that.
     */
    fun pictureWidth(cueSize: Float): Float =
        if (cueSize <= 0f || cueSize.isNaN()) 0.8f else (cueSize / TheaterGeometry.CAPTIONS_SHARE).coerceIn(0.05f, 1f)
}
