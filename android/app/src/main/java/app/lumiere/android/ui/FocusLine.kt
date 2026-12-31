package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val lineShape = RoundedCornerShape(10.dp)

/**
 * One line of a list on a TV, lit where it stands when the remote is on it. It never grows as a card does: a list follows the
 * edges of what is chosen, and rocked with every line that swelled and settled.
 */
@Composable
fun Modifier.focusLine(onClick: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    return hoverFocuses().onFocusChanged { focused = it.isFocused }.clip(lineShape)
        .background(if (focused) Palette.textPrimary.copy(alpha = 0.14f) else Color.Transparent)
        .border(2.dp, if (focused) Palette.textPrimary.copy(alpha = 0.9f) else Color.Transparent, lineShape)
        .keepsPlace().clickable(null, null, onClick = onClick)
}
