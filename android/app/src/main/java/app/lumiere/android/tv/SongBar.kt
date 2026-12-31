package app.lumiere.android.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.Music
import app.lumiere.android.music.PlayPause
import app.lumiere.android.music.cover
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.OverPage
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace

/** Where the remote is, for the song's bar along the foot of the TV. */
internal object SongBar {
    val play = FocusRequester()
    var on by mutableStateOf(false)
    private var takes = true
    val open: Boolean get() = takes

    /** [move]s the remote, never to the bar: a page still waiting for the Mac has nothing else to give it. */
    fun passedOver(move: () -> Boolean): Boolean {
        takes = false
        return try { move() } finally { takes = true }
    }
}

/**
 * The song on, along the foot of every page of the TV from the moment it plays until it is closed. It has a place of its own, so
 * that nothing on the page is under it. Down from the foot of a page comes to it, and so does Right from its edge; Up and Back return.
 */
@Composable
internal fun SongBar(state: AppState) = OverPage {
    val song = Music.current ?: return@OverPage
    DisposableEffect(Unit) { onDispose { SongBar.on = false } }
    BackHandler(SongBar.on) { OnPage.back() }
    Row(Modifier.fillMaxWidth().height(60.dp).background(Palette.chrome)
        .drawBehind {
            val part = if (Music.duration > 0) (Music.position / Music.duration).toFloat().coerceIn(0f, 1f) else 0f
            drawRect(Palette.border, Offset.Zero, Size(size.width, 2.dp.toPx()))
            drawRect(Palette.accent, Offset.Zero, Size(size.width * part, 2.dp.toPx()))
        }
        .onFocusChanged { SongBar.on = it.hasFocus }
        .focusProperties { canFocus = SongBar.open && !state.tvMenuOpen }
        .onPreviewKeyEvent { e ->
            val up = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
            up && OnPage.back()
        }
        .padding(horizontal = TvSpace.margin - 18.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        // The card first: gone with the remote on it, the bar would leave it to the first thing on the page.
        TvPill({ OnPage.back(); state.push(Screen.NowPlaying) }) {
            AlbumArt(cover(song, state.server, 120), Modifier.size(30.dp), 4.dp)
            Column(Modifier.padding(start = 12.dp).widthIn(max = 380.dp)) {
                Text(song.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (song.artistLine.isNotEmpty()) Text(song.artistLine, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        TvPill(Music::toggle, Modifier.focusRequester(SongBar.play)) { Icon(PlayPause.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(PlayPause.word) }
        TvPill(Music::next) { Icon(Icons.Default.SkipNext, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Next") }
        TvPill({ OnPage.back(); Music.stop() }) { Icon(Icons.Default.Close, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Close") }
    }
}

/** Right, where nothing more is to the right, goes to the song's bar: from the middle of a long list its foot is far away. */
@Composable
internal fun Modifier.rightGoesToSong(): Modifier {
    val focus = LocalFocusManager.current
    return onKeyEvent { e ->
        val key = e.nativeKeyEvent
        if (Music.current == null || key.keyCode != KeyEvent.KEYCODE_DPAD_RIGHT || key.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
        if (!SongBar.passedOver { focus.moveFocus(FocusDirection.Right) } && key.repeatCount == 0) runCatching { SongBar.play.requestFocus() }
        true
    }
}
