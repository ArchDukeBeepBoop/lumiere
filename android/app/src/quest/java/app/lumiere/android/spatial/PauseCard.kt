package app.lumiere.android.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.player.Theater
import app.lumiere.android.ui.Palette

/**
 * "You're watching", as Netflix and Apple TV show a paused film: the title, the episode and
 * its facts, the story, and how long is left and when it would end, with a still of it at the
 * right (none when there is no picture, or it can't be fetched) — above the film's bar,
 * once the pause has lasted as long as the house lights take, gone the moment it plays or a
 * menu opens. The words are pure, so they're tested.
 */
object PauseCard {
    const val WIDTH_M = 0.62f
    const val HEIGHT_M = 0.26f
    const val WIDTH_DP = 960f
    val HEIGHT_DP = WIDTH_DP * HEIGHT_M / WIDTH_M
    /** The card's inset, and the still's width: 16:9, it stands inside the card with room to spare. */
    const val INSET_V_DP = 22f
    const val STILL_DP = 340f

    /** Shown now; set by the room. */
    var shown by mutableStateOf(false)
    var left by mutableStateOf("")
    /** The device's clock style; set by the room. */
    var twentyFour: () -> Boolean = { true }

    /** Whether it shows: paused long enough, nothing else open over the film. */
    fun wanted(paused: Boolean, pausedForMs: Long, covered: Boolean): Boolean = !covered && Lights.up(paused, pausedForMs)

    /** "42 min left · ends at 22:41" (in the device's own clock style); empty with no length known. */
    fun left(posMs: Long, durMs: Long, nowMs: Long, twentyFour: Boolean, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        if (durMs <= 0) return ""
        val rest = (durMs - posMs).coerceAtLeast(0)
        val mins = (rest + 59_999) / 60_000
        val span = if (mins >= 60) "${mins / 60} h ${mins % 60} min left" else "$mins min left"
        val fmt = java.text.SimpleDateFormat(if (twentyFour) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).apply { timeZone = zone }
        // The end from the same whole minutes the span says, so "43 min left" never ends 42 minutes on.
        return "$span · ends at ${fmt.format(java.util.Date(nowMs + mins * 60_000))}"
    }

    @Composable
    fun Panel() {
        val info = Theater.info
        Row(Modifier.fillMaxSize().arrive().glass(Glass.CARD_DP).padding(horizontal = 30.dp, vertical = INSET_V_DP.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Words(info, Modifier.weight(1f))
            // A picture that can't be fetched (offline, or none on the server) leaves no empty frame behind.
            var failed by remember(info?.still) { mutableStateOf(false) }
            info?.still?.takeUnless { failed }?.let { url ->
                coil.compose.AsyncImage(url, null, contentScale = ContentScale.Crop, onError = { failed = true },
                    modifier = Modifier.padding(start = 26.dp).width(STILL_DP.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(Glass.inner(Glass.CARD_DP, 14).dp))
                        .background(Palette.surface))
            }
        }
    }

    @Composable
    private fun Words(info: Theater.Info?, modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Small words in the secondary grey: the accent reads at 4.5:1 only on solid ground, not on glass with a sky behind (Glass).
            Text("YOU'RE WATCHING", style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = Palette.textSecondary))
            Text(info?.title ?: FilmBar.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary))
            info?.facts?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary)) }
            info?.story?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Palette.textPrimary.copy(alpha = 0.9f))) }
            if (left.isNotEmpty()) Text(left, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.textSecondary, fontFeatureSettings = "tnum"))
        }
    }
}
