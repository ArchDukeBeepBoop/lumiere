@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton as PhoneIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.LocalContentColor as LocalTvContentColor
import app.lumiere.android.Flavor

// The app's buttons, chips and switches: the phone's own, and Compose for TV's where there is a remote, which grow and turn
// white when it is on them.

/** Words and icons in [colour]: Compose for TV's own controls tell only their own Text of it. */
@Composable
private fun Worded(colour: Color, style: TextStyle = LocalTextStyle.current, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalContentColor provides colour, LocalTextStyle provides style.copy(color = colour), content = content)

/** The phone's button: white with dark words for the main thing to do, frosted grey for the rest. */
@Composable
private fun PhoneButton(onClick: () -> Unit, modifier: Modifier, primary: Boolean, enabled: Boolean, content: @Composable RowScope.() -> Unit) {
    val ground = Color.White.copy(alpha = (if (primary) 1f else 0.16f) * (if (enabled) 1f else 0.5f))
    Row(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(ground)
        .then(if (enabled) Modifier.iosClick(onClick) else Modifier).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.Center, Alignment.CenterVertically) {
        Worded(if (primary) Color.Black else Color.White, IosType.headline) { content() }
    }
}

/** [primary]: the main thing to do here. */
@Composable
fun LButton(onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true,
            content: @Composable RowScope.() -> Unit) {
    if (!LocalFormFactor.current.isTv) { PhoneButton(onClick, modifier, primary, enabled, content); return }
    Button(onClick, modifier.pointable(enabled, onClick), enabled = enabled, scale = ButtonDefaults.scale(focusedScale = 1.06f),
        colors = ButtonDefaults.colors(
            containerColor = if (primary) Palette.accent else Palette.surfaceRaised.copy(alpha = 0.72f),
            contentColor = if (primary) Palette.onAccent else Palette.textPrimary,
            focusedContainerColor = Palette.textPrimary, focusedContentColor = Palette.canvas,
            disabledContainerColor = Palette.surfaceRaised.copy(alpha = 0.4f), disabledContentColor = Palette.textMuted,
        )) { Worded(LocalTvContentColor.current) { Row(verticalAlignment = Alignment.CenterVertically) { content() } } }
}

/** Words alone on a phone, in the accent. */
@Composable
fun LTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    if (LocalFormFactor.current.isTv) { LButton(onClick, modifier, primary = false, content = content); return }
    Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp)).iosClick(onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) { Worded(Palette.accent, IosType.headline) { content() } }
}

/** One of a few to choose from. */
@Composable
fun LChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    if (!LocalFormFactor.current.isTv) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(if (selected) Color.White else Palette.surface).iosClick(onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)) {
            Worded(if (selected) Color.Black else Palette.textPrimary, IosType.footnote.copy(fontWeight = FontWeight.SemiBold), label)
        }
        return
    }
    FilterChip(selected, onClick, Modifier.pointable(onClick = onClick), scale = FilterChipDefaults.scale(focusedScale = 1.1f),
        colors = FilterChipDefaults.colors(
            containerColor = Color.Transparent, contentColor = Palette.textSecondary,
            selectedContainerColor = Palette.surfaceRaised, selectedContentColor = Palette.textPrimary,
            focusedContainerColor = Palette.textPrimary, focusedContentColor = Palette.canvas,
            focusedSelectedContainerColor = Palette.textPrimary, focusedSelectedContentColor = Palette.canvas,
        )) { Worded(LocalTvContentColor.current, content = label) }
}

@Composable
fun LIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    if (!LocalFormFactor.current.isTv) { PhoneIconButton(onClick, modifier) { Box(content = content) }; return }
    var focused by remember { mutableStateOf(false) }
    IconButton(onClick, modifier.pointable(onClick = onClick).onFocusChanged { focused = it.isFocused }, scale = IconButtonDefaults.scale(focusedScale = 1.15f),
        colors = IconButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.textPrimary,
            focusedContainerColor = Palette.textPrimary, focusedContentColor = Palette.canvas)) {
        Worded(LocalTvContentColor.current) { CompositionLocalProvider(LocalPillFocused provides focused) { Box(content = content) } }
    }
}

/** Whether something is on. It only shows it: the row it stands in is what is pressed, once for a finger and once for a remote. */
@Composable
fun LSwitch(on: Boolean) = Switch(on, null, Modifier.semantics { toggleableState = ToggleableState(on) }, colors = SwitchDefaults.colors(
    checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent,
    checkedTrackColor = if (Flavor.phone) Tint.green else Palette.accent,
    uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent, uncheckedTrackColor = Palette.textMuted.copy(alpha = 0.45f)))

/** A thing that is on or off: its name, a line about it, and the switch. */
@Composable
fun SwitchRow(name: String, note: String?, on: Boolean, set: (Boolean) -> Unit) {
    // Set in only where the row lights up under the remote.
    val aside = if (LocalFormFactor.current.isTv) 10.dp else 0.dp
    Row(Modifier.fillMaxWidth().focusCard { set(!on) }.padding(vertical = 8.dp, horizontal = aside), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            note?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        }
        LSwitch(on)
    }
}

/** Has the remote as it appears, and again each time [turn] goes up, where what the remote was on has just gone. Not while [turn] is 0. */
@Composable
internal fun Modifier.takesRemote(turn: Int = 1): Modifier {
    val me = remember { FocusRequester() }
    val tv = LocalFormFactor.current.isTv
    LaunchedEffect(turn) { if (tv && turn > 0) runCatching { me.requestFocus() } }
    return focusRequester(me)
}
