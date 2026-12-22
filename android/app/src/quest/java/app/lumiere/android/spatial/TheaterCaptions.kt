package app.lumiere.android.spatial

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import app.lumiere.android.player.Theater
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth

/**
 * The film's captions under its screen: white with a soft shadow, centred,
 * the latest lines at the bottom, nothing at all between lines — the panel
 * is clear, so the room shows through it.
 */
@Composable
fun TheaterCaptions() {
    val lines = Theater.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }
    // Picture subtitles (a Blu-ray's PGS, a DVD's VobSub) have no text, only a bitmap: shown as they are, at their own size.
    val pictures = Theater.cues.filter { it.bitmap != null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            pictures.forEach { cue ->
                val b = cue.bitmap ?: return@forEach
                androidx.compose.foundation.Image(b.asImageBitmap(), null,
                    Modifier.fillMaxWidth(CaptionStyle.pictureWidth(cue.size)).aspectRatio(b.width.toFloat() / b.height.coerceAtLeast(1)))
            }
            // The player's own Size and Look (Subtitles › Style), as the window's captions take them.
            val prefs = app.lumiere.android.OpenApp.state?.settings
            val size = CaptionStyle.size(prefs?.subtitleSize)
            val look = prefs?.subtitleStyle ?: 0
            lines.forEach { line ->
                Text(line, textAlign = TextAlign.Center, color = Color(0xFFF3F4FA),
                    modifier = if (look == 2) Modifier.background(Color.Black.copy(alpha = 0.66f)).padding(horizontal = 10.dp, vertical = 2.dp) else Modifier,
                    style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = FontWeight.Medium,
                        shadow = when (look) { 0 -> Shadow(Color.Black, blurRadius = 8f); 1 -> Shadow(Color.Black, androidx.compose.ui.geometry.Offset(3f, 3f), 6f); else -> null }))
            }
        }
    }
}

/** The room's captions at the player's own Subtitles › Size: Small, Medium, Large, Extra Large. Pure, so it's tested. */
object CaptionStyle {
    val SIZES = listOf(24f, 30f, 36f, 42f)
    fun size(setting: Int?): Float = SIZES[(setting ?: 1).coerceIn(0, SIZES.lastIndex)]

    /**
     * How much of the captions' strip a picture subtitle takes across: its own share of the film's width
     * (Cue.size, as Media3 reads it from a PGS or VobSub), the strip being [TheaterGeometry.CAPTIONS_SHARE]
     * of the film's. Every one used to take 0.8 of the strip, so a line a third of the film wide came out
     * more than twice its size, soft, and taller than the strip, its top cut off.
     */
    fun pictureWidth(cueSize: Float): Float =
        if (cueSize <= 0f || cueSize.isNaN()) 0.8f else (cueSize / TheaterGeometry.CAPTIONS_SHARE).coerceIn(0.05f, 1f)
}
