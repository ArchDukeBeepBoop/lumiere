package app.lumiere.android.spatial

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.Chapter
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols

/**
 * The film's time on its bar, as Apple TV and Infuse show it: where you are at the line's left end,
 * what is left at its right, counted down; what has already arrived drawn paler ahead of the
 * film; and a break in the line where each chapter begins. Figures of one width, so the clock
 * doesn't jitter as its digits change. The arithmetic is pure, so it's tested.
 */
internal object BarTime {
    /** "1:02:11", or "42:07" under an hour. */
    fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** What is left, counted down with a true minus: "−1:02:11"; nothing while the length isn't known. */
    fun left(pos: Long, dur: Long): String = if (dur <= 0) "" else "\u2212" + clock((dur - pos).coerceAtLeast(0))

    /**
     * How much of the film has arrived, as a share of it: the player's buffer, in the film's own time. For
     * audio the server converts, the stream starts where it was asked to, [offsetMs] into the film (Clock).
     */
    fun buffered(offsetMs: Long, bufferedMs: Long, dur: Long): Float =
        if (dur <= 0) 0f else ((offsetMs + bufferedMs).toFloat() / dur).coerceIn(0f, 1f)

    /** Where chapters begin along the line, as shares of it: none at the very start or past the end. */
    fun ticks(chapters: List<Chapter>, dur: Long): List<Float> {
        if (dur <= 0) return emptyList()
        return chapters.map { (it.startSeconds * 1000 / dur).toFloat() }.filter { it > 0.002f && it < 0.998f }.distinct().sorted()
    }

    /** The chapter's name at [ms], where it has one of its own; "Chapter 3" says nothing the line doesn't. */
    fun chapterAt(chapters: List<Chapter>, ms: Long): String? =
        chapters.lastOrNull { it.startSeconds * 1000 <= ms }?.name?.takeIf { it.isNotBlank() && !it.startsWith("Chapter") }

    /** The clock's figures, each the same width. */
    val FIGURES = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum")
}

/** How the speaker looks: silent, quiet or full. Pure, so it's tested. */
internal object Volume {
    enum class Mark { OFF, LOW, HIGH }

    fun mark(level: Float): Mark = when { level <= SILENT -> Mark.OFF; level < 0.5f -> Mark.LOW; else -> Mark.HIGH }

    /**
     * A pinch on the speaker: silence, remembering the level ([before]), or back to it — half way when
     * there was nothing to go back to. Returns the new level and the one to come back to.
     */
    fun toggled(level: Float, before: Float): Pair<Float, Float> =
        if (level > SILENT) 0f to level else (before.takeIf { it > SILENT } ?: 0.5f) to before

    private const val SILENT = 0.001f
}

/**
 * Where you are in the film: the time at the line's left, the line itself (pinched anywhere or held
 * and dragged; the film goes there when you let go), and what is left at its right. While the line is
 * held, the left time is the time under the pinch, brighter: where letting go will take the film.
 */
@Composable
internal fun ScrubRow(pos: Long, dur: Long, scrub: Float?, buffered: Float, ticks: List<Float>, live: () -> Boolean,
                      onMiss: () -> Unit, onMove: (Float) -> Unit, onDone: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(BarTime.clock(FilmBar.timeAt(scrub, pos, dur)), Modifier.width(80.dp), textAlign = TextAlign.Start, maxLines = 1,
            style = BarTime.FIGURES.copy(fontWeight = if (scrub != null) FontWeight.Bold else FontWeight.Medium,
                color = if (scrub != null) Palette.textPrimary else Palette.textSecondary))
        SlideLine(if (dur > 0) pos.toFloat() / dur else 0f, Modifier.weight(1f).height(28.dp), live = live, onMiss = onMiss,
            buffered = buffered, ticks = ticks, onMove = onMove, onDone = onDone)
        Text(BarTime.left(FilmBar.timeAt(scrub, pos, dur), dur), Modifier.width(88.dp), textAlign = TextAlign.End, maxLines = 1,
            style = BarTime.FIGURES.copy(fontWeight = FontWeight.Medium, color = Palette.textSecondary))
    }
}

/** The film's own volume, under the headset's: the speaker (a pinch silences it, another brings it back), then its line. */
@Composable
internal fun VolumeControl(level: Float, onToggle: () -> Unit, live: () -> Boolean, onMiss: () -> Unit, onMove: (Float) -> Unit) {
    val symbol = when (Volume.mark(level)) { Volume.Mark.OFF -> Symbols.volumeOff; Volume.Mark.LOW -> Symbols.volumeLow; Volume.Mark.HIGH -> Symbols.volume }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(Pointed.TARGET_DP.dp).pointed(CircleShape, label = if (level > 0f) "Mute" else "Unmute", onClick = onToggle),
            contentAlignment = Alignment.Center) {
            Icon(symbol, if (level > 0f) "Mute" else "Unmute", Modifier.size(24.dp), tint = Palette.textPrimary)
        }
        SlideLine(level, Modifier.width(132.dp).height(Pointed.TARGET_DP.dp), live = live, onMiss = onMiss, onMove = onMove, onDone = {})
    }
}
