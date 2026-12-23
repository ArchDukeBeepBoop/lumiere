package app.lumiere.android.tv

import android.app.Activity
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.Tab
import app.lumiere.android.Updater
import app.lumiere.android.act
import app.lumiere.android.music.Music
import app.lumiere.android.toggleRoom
import app.lumiere.android.ui.Ambient
import app.lumiere.android.ui.LocalPillFocused
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TimeNow
import app.lumiere.android.ui.TvPill
import kotlinx.coroutines.delay

/** The TV's menu, down the left side of the page. Up and Down move along it, and Right puts it away. Back asks whether to leave Lumiere. */
@Composable
internal fun TvMenu(state: AppState, tabs: List<Tab>) {
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    val top = state.top
    val here = tabs.firstOrNull { it.owns(top) } ?: tabs.first()
    LaunchedEffect(state.tvMenuOpen) { if (state.tvMenuOpen) { delay(60); runCatching { first.requestFocus() } } }
    BackHandler(state.tvMenuOpen) { state.confirmExit = true }

    /** A row. It takes the remote only while the menu is open, and not as it slides away. */
    @Composable
    fun Item(label: String, icon: ImageVector, modifier: Modifier = Modifier, lit: Boolean = false, go: () -> Unit) =
        MenuItem(label, icon, lit, modifier.focusProperties { canFocus = state.tvMenuOpen }) { state.tvMenuOpen = false; go() }

    Box(Modifier.fillMaxHeight().background(Brush.horizontalGradient(listOf(Palette.canvas.copy(alpha = 0.85f), Palette.canvas.copy(alpha = 0f))))
        .onPreviewKeyEvent { e ->
            val right = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
            if (right) state.tvMenuOpen = false
            right
        }.padding(start = 24.dp, end = 48.dp, top = 24.dp, bottom = 24.dp), Alignment.CenterStart) {
        Column(Modifier.width(220.dp).clip(RoundedCornerShape(28.dp))
            .background(lerp(Palette.surface, Ambient.colour ?: Palette.surface, 0.35f)).padding(10.dp), Arrangement.spacedBy(4.dp)) {
            if (state.settings.showsClock) TimeNow(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 8.dp))
            state.homePosition?.takeIf { top == Screen.Home }?.let {
                Text(it, Modifier.padding(start = 14.dp, bottom = 6.dp), color = Palette.textMuted, style = MaterialTheme.typography.labelMedium)
            }
            tabs.forEach { tab -> Item(tab.label, tab.icon, if (tab == here) Modifier.focusRequester(first) else Modifier, tab.owns(top), tab.go) }
            Spacer(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
            if (Music.current != null) Item("Now Playing", Symbols.note) { state.push(Screen.NowPlaying) }
            Updater.ready?.let { update ->
                val label = when (val now = Updater.status) {
                    is Updater.Status.Fetching -> now.fraction?.let { "Downloading ${(it * 100).toInt()}%" } ?: "Downloading…"
                    is Updater.Status.Confirming -> "Install ${update.name}"
                    else -> "Update to ${update.name}"
                }
                Item(label, Symbols.download) { state.server?.takeIf { !Updater.busy }?.let { server -> state.act { Updater.install(context, server) } } }
            }
            if (state.privateLibraries.isNotEmpty() && context is Activity)
                Item(if (state.roomOpen) "Leave Private" else "Private", if (state.roomOpen) Icons.Default.LockOpen else Icons.Default.Lock, lit = state.roomOpen) {
                    state.tab(Screen.Home)
                    state.toggleRoom(context)
                }
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: ImageVector, lit: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val glow = if (!lit) Modifier else Modifier.drawBehind {
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), center, size.width * 0.75f), size.width * 0.75f)
    }
    TvPill(onClick, modifier.fillMaxWidth().then(glow), lit, if (lit) Palette.textPrimary else Palette.textSecondary) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        // The page that is open is underlined while the remote is on another. Drawn, not laid out: no row grows or shrinks.
        val line = if (lit && !LocalPillFocused.current) Palette.textPrimary else Color.Transparent
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.drawBehind {
            drawRoundRect(line, Offset(center.x - 9.dp.toPx(), size.height + 1.dp.toPx()), Size(18.dp.toPx(), 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        })
    }
}
