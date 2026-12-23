package app.lumiere.android.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.minutesInWords
import app.lumiere.android.player.Theater
import app.lumiere.android.ui.Palette
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A paused film's card, above its bar: the title, its facts and story, how long is left, and a still where there is
 * one. It comes once the pause has lasted as long as the house lights take, and pressing it plays the film on.
 */
object PauseCard {
    const val WIDTH_M = 0.62f
    const val HEIGHT_M = 0.26f
    const val WIDTH_DP = 960f
    val HEIGHT_DP = WIDTH_DP * HEIGHT_M / WIDTH_M
    /** The card's inset, and the still's width: 16:9, it stands inside the card with room to spare. */
    const val INSET_V_DP = 22f
    const val STILL_DP = 340f

    /** Shown now; set by the stage. */
    var shown by mutableStateOf(false)
    var left by mutableStateOf("")
    /** The device's clock style; set by the theater. */
    var twentyFour: () -> Boolean = { true }

    /** Whether it shows: paused long enough, with nothing else open over the film. */
    fun wanted(paused: Boolean, pausedForMs: Long, covered: Boolean): Boolean = !covered && Lights.up(paused, pausedForMs)

    /** "42 min left · ends at 22:41", in the device's own clock style. Empty with no length known. */
    fun left(posMs: Long, durMs: Long, nowMs: Long, twentyFour: Boolean, zone: TimeZone = TimeZone.getDefault()): String {
        if (durMs <= 0) return ""
        val rest = (durMs - posMs).coerceAtLeast(0)
        val mins = (rest + 59_999) / 60_000
        val fmt = SimpleDateFormat(if (twentyFour) "HH:mm" else "h:mm a", Locale.getDefault()).apply { timeZone = zone }
        // From the same whole minutes, so the two always agree.
        return "${minutesInWords(mins)} left · ends at ${fmt.format(Date(nowMs + mins * 60_000))}"
    }

    @Composable
    fun Panel() {
        val info = Theater.info
        Row(Modifier.fillMaxSize().arrive().glass(Glass.CARD_DP)
            .pointed(RoundedCornerShape(Glass.CARD_DP.dp), label = "Play", lifts = false) { Theater.player?.play(); FilmBar.wake() }
            .padding(horizontal = 30.dp, vertical = INSET_V_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(info, Modifier.weight(1f))
            // A picture that can't be fetched leaves no empty frame.
            var failed by remember(info?.still) { mutableStateOf(false) }
            info?.still?.takeUnless { failed }?.let { url ->
                AsyncImage(url, null, contentScale = ContentScale.Crop, onError = { failed = true },
                    modifier = Modifier.padding(start = 26.dp).width(STILL_DP.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(Glass.inner(Glass.CARD_DP, 14).dp))
                        .background(Palette.surface))
            }
        }
    }

    @Composable
    private fun Words(info: Theater.Info?, modifier: Modifier) {
        val quiet = TextStyle(fontSize = 15.sp, color = Palette.textSecondary)
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Small words take the secondary grey: the accent isn't legible on glass with a sky behind it (GlassTest).
            Text("PAUSED", style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = Palette.textSecondary))
            Text(info?.title ?: FilmBar.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary))
            info?.facts?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = quiet) }
            info?.story?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Palette.textPrimary.copy(alpha = 0.9f))) }
            if (left.isNotEmpty()) Text(left, style = quiet.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"))
        }
    }
}
