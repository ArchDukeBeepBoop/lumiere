package app.lumiere.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette

/** A place in the phone's tab bar, the TV's menu or the headset's: the pages it [owns], and how to [go] there. */
internal class Tab(val label: String, val icon: ImageVector, val owns: (Screen) -> Boolean, val go: () -> Unit)

/** The main places. Everything else is opened from within them. */
internal fun tabs(state: AppState, tv: Boolean): List<Tab> {
    fun tab(label: String, icon: ImageVector, screen: Screen) = Tab(label, icon, { it == screen }) { state.tab(screen) }
    val home = tab("Home", Marks.house, Screen.Home)
    val libraries = if (tv) Screen.TvLibrary else Screen.PhoneLibrary
    val library = Tab("Library", Marks.shelf, { it == libraries || it is Screen.Library }) { state.tab(libraries) }
    val search = tab("Search", Marks.lens, Screen.Search)
    val music = state.musicLibrary?.let { Tab("Music", Marks.record, { page -> page is Screen.Music }) { state.tab(Screen.Music(it)) } }
    val settings = Tab("Settings", Marks.sliders, { it == Screen.Settings }) { state.guarded { state.tab(Screen.Settings) } }
    // The headset's are behind its More button.
    return if (Flavor.quest) listOfNotNull(home, library, music, search) else if (tv) listOfNotNull(home, library, search, music, settings) else listOfNotNull(home, library, music, search, settings)
}

/** Along the foot of the phone. The tab lit is the one whose pages are open: a title opened from Library keeps Library lit. */
@Composable
internal fun PhoneTabBar(tabs: List<Tab>, state: AppState) {
    val haptic = LocalHapticFeedback.current
    val root = state.stack.getOrNull(1) ?: Screen.Home
    val current = tabs.firstOrNull { it.owns(root) } ?: tabs.first()
    Column(Modifier.fillMaxWidth().background(Palette.chrome)) {
        HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.1f))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
            tabs.forEach { tab ->
                val colour = if (tab != current) Palette.textMuted else if (state.roomOpen) Palette.textPrimary else Palette.accent
                Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    tab.go()
                }, Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                    Icon(tab.icon, null, Modifier.size(26.dp), tint = colour)
                    Text(tab.label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = colour, maxLines = 1)
                }
            }
        }
    }
}
