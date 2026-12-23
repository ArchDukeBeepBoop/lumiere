package app.lumiere.android.music

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector

/** The music's one button for both, as every page shows it. While a song loads it is Pause, though nothing is heard yet. */
internal object PlayPause {
    val icon: ImageVector get() = if (Music.offersPlay) Icons.Default.PlayArrow else Icons.Default.Pause
    val word: String get() = if (Music.offersPlay) "Play" else "Pause"
}
