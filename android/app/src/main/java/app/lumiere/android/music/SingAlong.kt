package app.lumiere.android.music

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.ui.OK_KEYS
import kotlinx.coroutines.delay

/** The lyrics with the whole screen to themselves, and the line the remote has gone to, if it has left the one being sung. */
@Stable
internal class SingAlong {
    var chosen by mutableStateOf<Int?>(null)
        private set

    /** Up and Down go from line to line, and OK sings from there; with none chosen it pauses. True when the key has done its work. */
    fun take(key: Int, lines: Lyrics.Lines, seek: (Double) -> Unit, pause: () -> Unit): Boolean {
        fun go(by: Int): Boolean { chosen = ((chosen ?: lines.sung ?: 0) + by).coerceIn(lines.lines.indices); return true }
        return when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> go(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> go(1)
            in OK_KEYS -> { chosen?.let { lines.lines.getOrNull(it)?.start }?.let(seek) ?: pause(); chosen = null; true }
            else -> false
        }
    }

    fun letGo() { chosen = null }
}

/** The line being sung is held a third of the way down, with those already sung faintest. A line chosen by hand is held there instead, for a while. */
@Composable
internal fun Sung(lyrics: Lyrics.Lines, height: Dp, along: SingAlong) {
    val sung = lyrics.sung
    val chosen = along.chosen
    val list = rememberLazyListState()
    LaunchedEffect(chosen, sung) { (chosen ?: sung)?.let { list.animateScrollToItem(it) } }
    LaunchedEffect(chosen) { if (chosen != null && lyrics.synced) { delay(5_000); along.letGo() } }
    LazyColumn(Modifier.fillMaxHeight().fillMaxWidth(), state = list, userScrollEnabled = false,
        contentPadding = PaddingValues(top = height * 0.3f, bottom = height * 0.6f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val lit = !lyrics.synced || i == (chosen ?: sung)
            val alpha by animateFloatAsState(if (lit) 1f else if (sung != null && i < sung) 0.25f else 0.4f, label = "lyric")
            Text(line.text.ifEmpty { "♪" }, fontSize = if (lyrics.synced) 34.sp else 24.sp, lineHeight = if (lyrics.synced) 42.sp else 32.sp,
                fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.alpha(alpha).fillMaxWidth())
        }
    }
}
