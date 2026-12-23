package app.lumiere.android.spatial

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.player.Entry
import app.lumiere.android.player.Theater
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols

/**
 * The player's menus as a glass list above the film's bar: the same choices as the TV's (Theater.entries). A row with a
 * value opens its list in place; the top row goes back up.
 */
object BarMenu {
    const val WIDTH_M = 0.51f
    const val HEIGHT_M = 0.4f
    const val WIDTH_DP = 600f
    const val HEIGHT_DP = 470f

    /** The menu open ("Audio", "Subtitles", "More"), or null. */
    var kind by mutableStateOf<String?>(null)
    /** Lists opened from rows, deepest last. */
    private var levels by mutableStateOf<List<Pair<String, () -> List<Entry>>>>(emptyList())
    /** Bumped by every choice, so the ticks are read afresh. */
    private var version by mutableIntStateOf(0)

    fun open(k: String) { levels = emptyList(); kind = if (kind == k) null else k }
    fun close() { kind = null; levels = emptyList() }
    /** Up a level, then shut. True when it did something. */
    fun back(): Boolean {
        if (kind == null) return false
        if (levels.isNotEmpty()) levels = levels.dropLast(1) else close()
        return true
    }

    @Composable
    fun Panel() {
        val k = kind ?: return
        @Suppress("UNUSED_EXPRESSION") version
        val level = levels.lastOrNull()
        val entries = (level?.second ?: { Theater.entries?.invoke(k).orEmpty() })()
        Column(Modifier.fillMaxSize().arrive().glass(Glass.PANEL_DP).padding(MenuLayout.INSET_DP.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (level != null) Row(Modifier.weight(1f).pointed(RoundedCornerShape(MenuLayout.ROW_DP.dp), label = "Back") { back() }
                    .padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Symbols.chevronRight, null, Modifier.size(20.dp).graphicsLayer { rotationZ = 180f }, tint = Palette.textPrimary)
                    Text(level.first, Modifier.padding(start = 8.dp), style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary))
                }
                else {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MenuLayout.TABS.forEach { t ->
                            Text(t, Modifier.pointed(RoundedCornerShape(50), rest = if (t == k) 0.18f else 0f) { levels = emptyList(); kind = t }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                style = TextStyle(fontSize = 16.sp, fontWeight = if (t == k) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (t == k) Palette.textPrimary else Palette.textSecondary))
                        }
                    }
                }
                CloseKey { close() }
            }
            if (k == "Info" && level == null) { InfoTab(); return@Column }
            // Two columns where a menu has two halves: what to play, then how.
            val (left, right) = if (level == null) MenuLayout.split(entries) else entries to emptyList()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) { left.forEach { e -> EntryRow(e) } }
                if (right.isNotEmpty()) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) { right.forEach { e -> EntryRow(e) } }
            }
        }
    }

    /** What is playing: its name, facts and story. */
    @Composable
    private fun InfoTab() {
        val info = Theater.info
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(info?.title ?: FilmBar.title, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary))
            info?.facts?.takeIf { it.isNotBlank() }?.let { Text(it, style = TextStyle(fontSize = 14.sp, color = Palette.textSecondary)) }
            Text(info?.story?.takeIf { it.isNotBlank() } ?: "No synopsis for this title.",
                style = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, color = Palette.textPrimary.copy(alpha = if (info?.story.isNullOrBlank()) 0.6f else 0.92f)))
        }
    }

    @Composable
    private fun EntryRow(e: Entry) {
        fun row(onClick: () -> Unit) = Modifier.fillMaxWidth().heightIn(min = Pointed.TARGET_DP.dp).pointed(RoundedCornerShape(MenuLayout.ROW_DP.dp), onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
        val text = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = Palette.textPrimary)
        when (e) {
            is Entry.Caption -> Text(e.text.uppercase(), Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.textSecondary, letterSpacing = 1.sp))
            is Entry.Choice -> Row(row { e.act(); version++; if (e.closes) close() }, verticalAlignment = Alignment.CenterVertically) {
                TickSlot(e.on, MenuLayout.TICK_DP)
                Text(e.label, style = text)
            }
            is Entry.Link -> Row(row { levels = levels + (e.label to e.open) }, verticalAlignment = Alignment.CenterVertically) {
                Text(e.label, Modifier.weight(1f), style = text)
                e.value?.let { Text(it, maxLines = 1, style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary)) }
                Icon(Symbols.chevronRight, null, Modifier.padding(start = 6.dp).size(16.dp), tint = Palette.textSecondary)
            }
            is Entry.Action -> Row(row { close(); e.act() }, verticalAlignment = Alignment.CenterVertically) { Text(e.label, style = text) }
            is Entry.Custom -> e.content(Modifier.padding(12.dp))
        }
    }
}

/** How the menu is laid out. */
internal object MenuLayout {
    val TABS = listOf("Info", "Audio", "Subtitles", "More")

    /** The panel's inset, and its rows' corners nested in the panel's. */
    const val INSET_DP = 14
    val ROW_DP = Glass.inner(Glass.PANEL_DP, INSET_DP)
    /** The slot every row keeps for its tick. */
    const val TICK_DP = 30

    /** Everything before a menu's first heading, and the rest: the tracks, then how they sound or look. */
    fun split(entries: List<Entry>): Pair<List<Entry>, List<Entry>> {
        val at = entries.indexOfFirst { it is Entry.Caption }
        return if (at <= 0) entries to emptyList() else entries.take(at) to entries.drop(at)
    }
}
