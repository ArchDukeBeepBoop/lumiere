package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor as LocalTvContentColor
import androidx.tv.material3.Surface
import app.lumiere.android.Flavor

/** Whatever a remote picks from a list: clear at rest, frosted when it is the current choice, and white with dark words when the remote is on it. */
@Composable
fun TvPill(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, tint: Color = Palette.textPrimary,
           shape: Shape = RoundedCornerShape(50), focusedScale: Float = 1.04f, content: @Composable RowScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(onClick, modifier.pointable(onClick = onClick).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape), scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
        colors = ClickableSurfaceDefaults.colors(containerColor = if (selected) Palette.surfaceRaised else Color.Transparent, contentColor = tint,
            focusedContainerColor = Palette.textPrimary, focusedContentColor = Palette.canvas)) {
        val words = MaterialTheme.typography
        MaterialTheme(typography = remember(words) { words.uncoloured() }) {
            CompositionLocalProvider(LocalContentColor provides LocalTvContentColor.current, LocalPillFocused provides focused) {
                // Pinched in the headset, so never under Horizon OS's 48 dp.
                Row(Modifier.heightIn(min = if (Flavor.quest) 48.dp else 0.dp).padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
    }
}

/** The same styles in the colour of what they are on. The theme's own stay white, and would on a white pill too. */
private fun Typography.uncoloured(): Typography {
    fun plain(style: TextStyle) = style.copy(color = Color.Unspecified)
    return copy(titleLarge = plain(titleLarge), titleMedium = plain(titleMedium), titleSmall = plain(titleSmall), bodyLarge = plain(bodyLarge),
        bodyMedium = plain(bodyMedium), bodySmall = plain(bodySmall), labelLarge = plain(labelLarge), labelMedium = plain(labelMedium), labelSmall = plain(labelSmall))
}

/** Whether the remote is on the pill round this. */
val LocalPillFocused = compositionLocalOf { false }

/** [colour] at rest, and the pill's own dark words with the remote on it. */
@Composable
fun pillTint(colour: Color): Color = if (LocalPillFocused.current) LocalContentColor.current else colour

/** For what a held OK opens: its release, and the repeats still arriving, are not for the first thing chosen in there. */
@Composable
fun Modifier.ignoreHeldOk(): Modifier {
    val pressed = remember { booleanArrayOf(false) }
    return onPreviewKeyEvent { e ->
        val key = e.nativeKeyEvent
        when {
            key.keyCode !in OK_KEYS || pressed[0] -> false
            key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0 -> { pressed[0] = true; false }
            else -> true
        }
    }
}

/** On a dialog's panel: the remote moves among its own controls and never to the page behind. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.holdsRemote(until: () -> Boolean = { false }): Modifier = focusProperties { exit = { if (until()) FocusRequester.Default else FocusRequester.Cancel } }.focusGroup()

/** Over something else: a tap that misses is not for what is behind. */
fun Modifier.takesTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** A title's facts under its name, its rating and length in outlines. */
@Composable
fun FactPills(year: String?, length: String?, rating: String?, rest: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val plain = TextStyle(fontSize = 15.sp, color = Color.White.copy(alpha = 0.9f))
        year?.let { Text(it, style = plain) }
        listOfNotNull(rating, length).forEach {
            Text(it, style = plain.copy(fontSize = 13.sp), modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp))
        }
        if (rest.isNotEmpty()) Text(rest.joinToString("  ·  "), style = plain, maxLines = 1)
    }
}
