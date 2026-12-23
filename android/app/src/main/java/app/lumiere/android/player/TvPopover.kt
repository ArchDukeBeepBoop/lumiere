package app.lumiere.android.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.ui.Mark
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.holdsRemote
import app.lumiere.android.ui.ignoreHeldOk
import app.lumiere.android.ui.pillTint
import kotlinx.coroutines.delay

private val rowText = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium)
private val rowShape = RoundedCornerShape(10.dp)

/** The row last used in each menu, by its path, so that a menu opens where it was left. */
private val lastUsed = mutableMapOf<String, String>()

private val Entry.label: String?
    get() = when (this) { is Entry.Choice -> label; is Entry.Link -> label; is Entry.Action -> label; is Entry.Caption, is Entry.Custom -> null }

/**
 * A menu on the TV, above the bar's buttons at the right. A row with a value opens its list in place, and Back goes up a level
 * before it closes. [onAt] hears which list is open, and the row the remote is on.
 */
@Composable
internal fun TvPopover(title: String, entries: () -> List<Entry>, onAt: (list: String?, row: String?) -> Unit, onClose: () -> Unit) {
    val levels = remember { mutableStateListOf<Pair<String, () -> List<Entry>>>() }
    val (heading, list) = levels.lastOrNull() ?: (title to entries)
    val first = remember(levels.size) { FocusRequester() }
    LaunchedEffect(levels.size) {
        onAt(levels.lastOrNull()?.first, null)
        delay(40)
        runCatching { first.requestFocus() }
    }
    BackHandler { if (levels.isNotEmpty()) levels.removeAt(levels.lastIndex) else onClose() }
    val rows = list()
    val path = (listOf(title) + levels.map { it.first }).joinToString("/")
    // The remote lands on the row last used here, else the current choice, else the first.
    val landing = lastUsed[path]?.let { used -> rows.indexOfFirst { it.label == used } }?.takeIf { it >= 0 }
        ?: rows.indexOfFirst { it is Entry.Choice && it.on }.takeIf { it >= 0 } ?: rows.indexOfFirst { it !is Entry.Caption }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.holdsRemote().ignoreHeldOk().padding(end = 56.dp, bottom = 168.dp).width(320.dp).heightIn(max = 340.dp)
            // Nearly solid, so that the picture moving behind never shows through the rows.
            .background(Palette.menuOverFilm, RoundedCornerShape(18.dp)).padding(8.dp)) {
            Text(heading, Modifier.padding(start = 12.dp, top = 4.dp, bottom = 6.dp), style = rowText.copy(fontSize = 13.sp, color = Palette.textSecondary))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(rows) { i, e ->
                    Line(e, (if (i == landing) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { if (it.hasFocus) onAt(levels.lastOrNull()?.first, e.label) }) {
                        e.label?.let { lastUsed[path] = it }
                        when (e) {
                            is Entry.Choice -> { e.act(); if (e.closes) onClose() }
                            is Entry.Link -> levels += e.label to e.open
                            is Entry.Action -> { onClose(); e.act() }
                            is Entry.Caption, is Entry.Custom -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Line(e: Entry, modifier: Modifier, onUse: () -> Unit) {
    when (e) {
        is Entry.Caption -> Text(e.text.uppercase(), Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp),
            style = rowText.copy(fontSize = 11.sp, letterSpacing = 1.sp, color = Palette.textMuted))
        is Entry.Custom -> e.content(modifier)
        else -> TvPill(onUse, modifier.fillMaxWidth(), shape = rowShape) {
            if (e is Entry.Choice) {
                Box(Modifier.size(20.dp)) { if (e.on) Mark(Symbols.check, size = 16.dp) }
                Spacer(Modifier.width(8.dp))
            }
            Text(e.label.orEmpty(), Modifier.weight(1f).alignByBaseline(), style = rowText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e is Entry.Link) {
                e.value?.let { Text(it, Modifier.alignByBaseline(), style = rowText.copy(fontSize = 14.sp), color = pillTint(Palette.textSecondary), maxLines = 1) }
                Spacer(Modifier.width(6.dp))
                Mark(Symbols.chevronRight, size = 14.dp, tint = pillTint(Palette.textMuted))
            }
        }
    }
}
