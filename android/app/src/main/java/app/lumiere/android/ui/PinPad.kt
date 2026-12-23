package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val DIGITS = 4

/** What has been typed of a PIN. [takes] is given it once it is whole, and says whether it will do. */
internal class PinTyped(private val takes: (String) -> Boolean) {
    var digits by mutableStateOf("")
        private set
    /** The last one was refused. */
    var wrong by mutableStateOf(false)
        private set

    fun type(digit: Int) {
        wrong = false
        digits += digit
        if (digits.length == DIGITS) { wrong = !takes(digits); digits = "" }
    }
    fun erase() { digits = digits.dropLast(1) }
}

/**
 * Four digits, asked for before Settings or the private room on a device with no screen lock of its own, such as a
 * projector. [takes] is given them, and says whether they will do. The remote's number keys type them too.
 */
@Composable
fun PinPad(title: String, takes: (String) -> Boolean, onCancel: () -> Unit) {
    val latest by rememberUpdatedState(takes)
    val pin = remember { PinTyped { latest(it) } }
    val middle = remember { FocusRequester() }
    BackHandler(onBack = onCancel)
    LaunchedEffect(Unit) { delay(80); runCatching { middle.requestFocus() } }

    @Composable
    fun Key(modifier: Modifier = Modifier, press: () -> Unit, label: @Composable () -> Unit) =
        LButton(press, modifier.width(76.dp), primary = false) { Box(Modifier.weight(1f), Alignment.Center) { label() } }

    Box(Modifier.fillMaxSize().takesTaps().background(Palette.overPage), Alignment.Center) {
        Column(Modifier.holdsRemote().ignoreHeldOk().onPreviewKeyEvent { e ->
            val key = e.nativeKeyEvent
            when {
                key.action != KeyEvent.ACTION_DOWN -> false
                key.keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { pin.type(key.keyCode - KeyEvent.KEYCODE_0); true }
                key.keyCode == KeyEvent.KEYCODE_DEL -> { pin.erase(); true }
                else -> false
            }
        }.frosted(22).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
                repeat(DIGITS) { i ->
                    Box(Modifier.size(14.dp).border(1.5.dp, Palette.textPrimary, CircleShape)
                        .background(if (i < pin.digits.length) Palette.textPrimary else Color.Transparent, CircleShape))
                }
            }
            // Its line is there from the start, or the keys would move under the finger.
            Text(if (pin.wrong) "That isn't the PIN." else "", style = MaterialTheme.typography.bodyMedium, color = Palette.danger)
            (1..9).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { n -> Key(if (n == 5) Modifier.focusRequester(middle) else Modifier, { pin.type(n) }) { Text("$n") } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Key(press = pin::erase) { Icon(Icons.AutoMirrored.Filled.Backspace, "Erase", Modifier.size(20.dp)) }
                Key(press = { pin.type(0) }) { Text("0") }
                Key(press = onCancel) { Icon(Icons.Default.Close, "Cancel", Modifier.size(20.dp)) }
            }
        }
    }
}
