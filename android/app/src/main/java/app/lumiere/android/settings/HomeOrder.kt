package app.lumiere.android.settings

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import app.lumiere.android.Prefs
import app.lumiere.android.TvRows
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pillTint

/** [row] by so many places down Home, or up it. */
private fun Prefs.move(row: String, by: Int) {
    val at = tvRowOrder.indexOf(row)
    if (at + by in tvRowOrder.indices) tvRowOrder = tvRowOrder.toMutableList().apply { add(at + by, removeAt(at)) }
}

private fun Prefs.showOrHide(row: String) { tvRowsHidden = if (row in tvRowsHidden) tvRowsHidden - row else tvRowsHidden + row }

/** Home's rows for a remote: OK picks one up, up and down move it, and OK sets it down. */
@Composable
internal fun HomeOrder(p: Prefs) {
    var held by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Each by its own name, so the remote goes along with the one it holds.
        p.tvRowOrder.forEachIndexed { i, row -> key(row) { HomeRowName(p, row, i, held == row) { held = if (held == row) null else row } } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeRowName(p: Prefs, row: String, at: Int, held: Boolean, pickUp: () -> Unit) {
    val hidden = row in p.tvRowsHidden
    val colour = when { held -> Palette.accent; hidden -> Palette.textMuted; else -> Palette.textPrimary }
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(at) { if (held) inView.bringIntoView() }
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(inView).onPreviewKeyEvent { e ->
        val key = e.nativeKeyEvent
        if (key.action != KeyEvent.ACTION_DOWN || !held) return@onPreviewKeyEvent false
        when (key.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> { p.move(row, -1); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { p.move(row, 1); true }
            else -> false
        }
    }.focusCard({}, pickUp) { p.showOrHide(row) }.padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(if (held) Icons.Default.SwapVert else if (hidden) Icons.Default.RadioButtonUnchecked else Icons.Default.CheckCircle, null, Modifier.size(18.dp), colour)
        Text(TvRows.name(row), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colour)
        if (hidden) Text("Hidden", style = MaterialTheme.typography.labelMedium)
    }
}

/** The same for a hand: a mark that shows or hides a row, and an arrow each way. */
@Composable
internal fun HomeOrderByHand(p: Prefs) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val order = p.tvRowOrder
    order.forEachIndexed { i, row -> key(row) {
        val hidden = row in p.tvRowsHidden
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TvPill({ p.showOrHide(row) }) {
                Icon(if (hidden) Icons.Default.RadioButtonUnchecked else Icons.Default.CheckCircle, if (hidden) "Show" else "Hide", Modifier.size(22.dp),
                    pillTint(if (hidden) Palette.textMuted else Palette.accent))
            }
            Text(TvRows.name(row), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium,
                color = if (hidden) Palette.textMuted else Palette.textPrimary)
            if (i > 0) TvPill({ p.move(row, -1) }) { Icon(Icons.Default.KeyboardArrowUp, "Move up", Modifier.size(22.dp)) }
            if (i < order.lastIndex) TvPill({ p.move(row, 1) }) { Icon(Icons.Default.KeyboardArrowDown, "Move down", Modifier.size(22.dp)) }
        }
    } }
}
