package app.lumiere.android.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import app.lumiere.android.Flavor

// The controls of Compose for TV hear only a remote. In the headset they are pointed at, and these hear that for them. On a TV and a phone they do nothing.
private val pointerAware get() = Flavor.quest

/** A pinch or trigger on this clicks it. */
@Composable
fun Modifier.pointerTap(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    if (!pointerAware || !enabled) return this
    val latest by rememberUpdatedState(onClick)
    return pointerInput(Unit) { detectTapGestures(onTap = { latest() }) }
}

/** Pointing at this gives it the remote's focus, so that it lights before it is pinched. */
@Composable
fun Modifier.hoverFocuses(): Modifier {
    if (!pointerAware) return this
    val focus = remember { FocusRequester() }
    return focusRequester(focus).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Enter) runCatching { focus.requestFocus() }
            }
        }
    }
}

/** For every control of Compose for TV's: lit when pointed at, clicked when pinched, and come back to with its page. */
@Composable
fun Modifier.pointable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    pointerTap(enabled, onClick).hoverFocuses().keepsPlace()
