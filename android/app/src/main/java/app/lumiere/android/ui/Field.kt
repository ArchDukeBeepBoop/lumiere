package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/** Somewhere to type, [lines] tall. [done]: what the keyboard's own Done does, besides putting it away. */
@Composable
fun LField(value: String, set: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), label: String? = null, hint: String? = null,
           lines: Int = 1, keys: KeyboardType = KeyboardType.Text, done: () -> Unit = {}) {
    val tv = LocalFormFactor.current.isTv

    @Composable
    fun Typed(modifier: Modifier, look: MutableInteractionSource? = null, away: () -> Unit = {}) =
        OutlinedTextField(value, set, modifier, label = label?.let { { Text(it) } }, placeholder = hint?.let { { Text(it) } }, singleLine = lines == 1, minLines = lines,
            visualTransformation = if (keys == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keys, imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { defaultKeyboardAction(ImeAction.Done); away(); done() }),
            interactionSource = look, colors = if (tv) OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.textPrimary) else OutlinedTextFieldDefaults.colors())

    if (tv) Framed(modifier) { typed, look, away -> Typed(typed, look, away) } else Typed(modifier)
}

/**
 * On a TV the remote stops on the field's frame, and OK types in it. A bare field opens the keyboard each time the remote passes
 * over it, and with some remotes there is no way out of it again.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Framed(modifier: Modifier, field: @Composable (Modifier, MutableInteractionSource, away: () -> Unit) -> Unit) {
    val frame = remember { FocusRequester() }
    val inside = remember { FocusRequester() }
    val look = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shown = WindowInsets.isImeVisible
    val place = remember { BringIntoViewRequester() }
    val height = WindowInsets.ime
    val density = LocalDensity.current
    var typing by remember { mutableStateOf(false) }
    fun leave() { if (typing) frame.requestFocus() }
    LaunchedEffect(shown) { if (!shown) leave() }
    // The page grows shorter as the keyboard comes up, and the field is to be above it still.
    LaunchedEffect(typing) { if (typing) snapshotFlow { height.getBottom(density) }.collect { place.bringIntoView() } }
    BackHandler(typing, ::leave)
    // Pointed at while its keyboard is up, it keeps what is being typed.
    val pointed = if (typing) Modifier else Modifier.hoverFocuses()
    Box(modifier.bringIntoViewRequester(place).then(pointed).keepsPlace().onKeyEvent {
        val key = it.nativeKeyEvent
        val ok = key.keyCode in OK_KEYS && key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0
        if (ok) { inside.requestFocus(); keyboard?.show() }
        ok
    }.focusRequester(frame).focusable(interactionSource = look)) {
        field(Modifier.fillMaxWidth().focusRequester(inside).onFocusChanged { typing = it.isFocused }.onPreviewKeyEvent {
            val key = it.nativeKeyEvent
            val way = when (key.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up; KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down; else -> null }
            if (way == null || key.action != KeyEvent.ACTION_DOWN) false else { leave(); focus.moveFocus(way); true }
        }, look, ::leave)
    }
}
