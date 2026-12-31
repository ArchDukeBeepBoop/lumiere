package app.lumiere.android.music

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.OK_KEYS
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How wide the letters are. */
internal val RAIL = 36.dp

/** The row a jump came to, which the remote goes to from the letters. */
internal class Landing {
    private var row by mutableStateOf<Int?>(null)
    private val here = FocusRequester()

    fun on(index: Int): Modifier = if (index == row) Modifier.focusRequester(here) else Modifier

    suspend fun at(index: Int) {
        row = index
        // It has to be drawn before it can take the remote.
        repeat(2) { withFrameNanos { } }
        runCatching { here.requestFocus() }
    }
}

/**
 * The letters down the right of a long list. Up and Down go along them and the list follows; Left or OK goes to what is there.
 * [now]: the letter the list is at. [jump] takes the list to a letter, and says to which row.
 */
@Composable
internal fun LetterRail(now: () -> String?, landing: Landing, jump: suspend (String) -> Int?) {
    var at by remember { mutableIntStateOf(0) }
    var on by remember { mutableStateOf(false) }
    /** The letter asked for since the remote came, and the row it came to. */
    var asked by remember { mutableStateOf<Int?>(null) }
    var reached by remember { mutableStateOf<Pair<Int, Int?>?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun go(letter: Int): Int? {
        reached?.takeIf { it.first == letter }?.let { return it.second }
        return tryTo { jump(LETTERS[letter]) }.onSuccess { reached = letter to it }.onFailure { Notice.failed(it.inWords()) }.getOrNull()
    }
    LaunchedEffect(asked) { asked?.let { delay(200); go(it) } }

    /** Back into the list: to the letter asked for, or to where the remote came from. */
    fun leave() {
        val letter = asked
        if (letter == null) OnPage.back() else scope.launch { go(letter)?.let { landing.at(it) } ?: OnPage.back() }
    }

    BoxWithConstraints(Modifier.width(RAIL).fillMaxHeight()) {
        Column(Modifier.fillMaxSize().padding(top = 4.dp, bottom = 8.dp, end = 8.dp)
            .onFocusChanged {
                on = it.isFocused
                if (on) { at = LETTERS.indexOf(now()).coerceAtLeast(0); asked = null; reached = null }
            }
            .onKeyEvent { e ->
                val key = e.nativeKeyEvent
                fun step(by: Int): Boolean { val to = at + by; if (to !in LETTERS.indices) return false; at = to; asked = to; return true }
                when {
                    key.keyCode in OK_KEYS -> { if (key.action == KeyEvent.ACTION_UP) leave(); true }
                    key.action != KeyEvent.ACTION_DOWN -> false
                    key.keyCode == KeyEvent.KEYCODE_DPAD_UP -> step(-1)
                    key.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> step(1)
                    key.keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> { leave(); true }
                    else -> false
                }
            }
            // A hand in the headset points at a letter.
            .pointerInput(Unit) { detectTapGestures { p -> at = (p.y / size.height * LETTERS.size).toInt().coerceIn(LETTERS.indices); asked = at } }
            .semantics { contentDescription = "Jump to a letter" }
            .clip(RoundedCornerShape(50)).background(if (on) Palette.surfaceRaised else Color.Transparent).focusable()) {
            LETTERS.forEachIndexed { i, letter ->
                val lit = on && i == at
                Box(Modifier.weight(1f).fillMaxWidth().background(if (lit) Palette.textPrimary else Color.Transparent), Alignment.Center) {
                    Text(letter, Modifier.wrapContentSize(unbounded = true), style = TextStyle(fontSize = 10.sp, lineHeight = 11.sp, fontWeight = if (lit) FontWeight.Bold else FontWeight.Medium,
                        color = if (lit) Palette.canvas else Palette.textSecondary), softWrap = false)
                }
            }
        }
        // Large beside it: the letters are too small to be followed from across a room.
        val y = (maxHeight * ((at + 0.5f) / LETTERS.size) - TILE / 2).coerceIn(0.dp, maxHeight - TILE)
        if (on) Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = -TILE - 12.dp, y = y).size(TILE)
            .background(Palette.textPrimary, RoundedCornerShape(16.dp)), Alignment.Center) {
            Text(LETTERS[at], fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Palette.canvas)
        }
    }
}

private val TILE = 72.dp
