package app.lumiere.android.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.QuestPlaces
import app.lumiere.android.Screen
import app.lumiere.android.Tab
import app.lumiere.android.libraries
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.Music
import app.lumiere.android.music.PlayPause
import app.lumiere.android.music.cover
import app.lumiere.android.pageOf
import app.lumiere.android.toggleRoom

/** Somewhere to go from the bar, and whether you are there. */
private class Way(val label: String, val icon: ImageVector, val on: Boolean = false, val go: () -> Unit)

/** The headset's places: a capsule of glass above the page with the main ones, and the rest behind its last button. */
@Composable
internal fun QuestTabBar(state: AppState, tabs: List<Tab>, top: Screen, modifier: Modifier) {
    val root = state.stack.getOrNull(1) ?: Screen.Home
    val activity = LocalActivity.current
    val main = tabs.map { Way(it.label, it.icon, it.owns(root), it.go) }
    val more = listOfNotNull(
        Way("Favourites", Icons.Default.Star, root == Screen.Favourites) { state.tab(Screen.Favourites) },
        state.libraries.firstOrNull { ImmersiveTag.isLibrary(it.name) }?.let { Way("Immersive", Icons.Default.ViewInAr, (root as? Screen.Library)?.view?.id == it.id) { state.tab(pageOf(it)) } },
        Way("Collections", Icons.Default.Collections, root == Screen.Collections) { state.tab(Screen.Collections) },
        Way("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, root is Screen.Playlist || root == Screen.Playlists) { state.tab(Screen.Playlists) },
        Way("Downloaded", Icons.Default.Download, root == Screen.Downloads) { state.tab(Screen.Downloads) },
        Way(ON_DEVICE, Icons.Default.Folder, root == Screen.OnThisPhone) { state.tab(Screen.OnThisPhone) },
        Music.current?.let { Way("Now Playing", Icons.Default.GraphicEq) { state.push(Screen.NowPlaying) } },
        activity?.takeIf { state.privateLibraries.isNotEmpty() }?.let {
            Way(if (state.roomOpen) "Leave Private Room" else "Private Room", if (state.roomOpen) Icons.Default.LockOpen else Icons.Default.Lock, state.roomOpen) {
                state.tab(Screen.Home)
                state.toggleRoom(it)
            }
        },
        Way("Settings", Icons.Default.Settings, root == Screen.Settings) { state.guarded { state.tab(Screen.Settings) } },
    )
    // The ground glows in the colour of the place that is open, and in the title's on a page further in.
    val section = if (top == root) (main + more).firstOrNull { it.on }?.label else null
    LaunchedEffect(section) { QuestGround.section = QuestGround.sectionColour(section) }
    LaunchedEffect(top) { QuestGround.point(null) }

    val song = Music.current
    Row(modifier.padding(top = 14.dp, bottom = 6.dp).shadow(14.dp, RoundedCornerShape(50)).background(Palette.chrome.copy(alpha = 0.72f))
        .border(0.75.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50)).padding(6.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        if (song != null) { SongPill(state); Spacer(Modifier.width(6.dp)) }
        // A narrow window, or a song in the bar, leaves the tabs only their icons.
        val roomy = LocalConfiguration.current.screenWidthDp >= if (song != null) 1180 else 900
        main.forEach { TabPill(it, named = roomy) }
        More(more)
    }
}

/** The button with the rest behind it, and at their foot where films play. */
@Composable
private fun More(ways: List<Way>) {
    var open by remember { mutableStateOf(false) }
    Box {
        TabPill(Way("More", Icons.Default.MoreHoriz, open || ways.any { it.on }) { open = !open }, named = false)
        DropdownMenu(open, { open = false }, containerColor = Palette.chrome, shape = RoundedCornerShape(24.dp), border = edge()) {
            Column(Modifier.width(280.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(2.dp)) {
                ways.forEach { way -> WideRow(way) { open = false; way.go() } }
                WhereToWatch(Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun edge() = BorderStroke(1.dp, Palette.textPrimary.copy(alpha = 0.10f))

/** What can be pinched: it lifts and brightens while it is pointed at. */
@Composable
private fun Pinchable(way: Way, lit: Color, corner: RoundedCornerShape, lift: Float, modifier: Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val over by hover.collectIsHoveredAsState()
    val size by animateFloatAsState(if (over) lift else 1f, label = "lift")
    Row(modifier.graphicsLayer { scaleX = size; scaleY = size }.clip(corner)
        .background(if (way.on) lit else if (over) Color.White.copy(alpha = 0.09f) else Color.Transparent)
        .hoverable(hover).clickable(onClickLabel = way.label, onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically, content)
}

@Composable
private fun TabPill(way: Way, named: Boolean) {
    val colour = if (way.on) Palette.textPrimary else Palette.textSecondary
    Pinchable(way, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50), 1.06f, Modifier.height(52.dp), way.go) {
        Icon(way.icon, way.label.takeUnless { named }, Modifier.size(22.dp), tint = colour)
        if (named) Text(way.label, Modifier.padding(end = 4.dp), maxLines = 1, style = words(16, way.on, colour))
    }
}

@Composable
private fun WideRow(way: Way, onClick: () -> Unit) {
    Pinchable(way, Palette.surfaceRaised, RoundedCornerShape(14.dp), 1.04f, Modifier.fillMaxWidth().height(48.dp), onClick) {
        Icon(way.icon, null, Modifier.size(24.dp), tint = if (way.on) Palette.accent else Palette.textSecondary)
        Text(way.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = words(17, way.on, if (way.on) Palette.textPrimary else Palette.textSecondary))
    }
}

private fun words(size: Int, bold: Boolean, colour: Color) = TextStyle(fontSize = size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium, color = colour)

/** The place round you while a film plays. A pinch lists them all. */
@Composable
private fun WhereToWatch(modifier: Modifier) {
    val theater = QuestPlaces.of(LocalContext.current)
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        DropdownMenu(open, { open = false }, containerColor = Palette.surfaceRaised, shape = RoundedCornerShape(18.dp), border = edge()) {
            QuestPlaces.all.forEachIndexed { i, (_, name) ->
                DropdownMenuItem({
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Every row keeps the room for a tick, so that the names stay in line.
                        Box(Modifier.width(TICK_SLOT_DP.dp)) { if (i == theater.chosen) Mark(Symbols.check, size = 18.dp, tint = Palette.accent) }
                        Text(name, style = TextStyle(fontSize = 16.sp, color = Palette.textPrimary))
                    }
                }, { theater.chosen = i; open = false })
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surface).clickable(onClickLabel = "Where to watch") { open = true }.padding(14.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Default.Weekend, null, Modifier.size(24.dp), tint = Palette.textSecondary)
            Column {
                Text("Where to watch", style = TextStyle(fontSize = 12.sp, color = Palette.textMuted))
                Text(QuestPlaces.all[theater.chosen].second, maxLines = 1, overflow = TextOverflow.Ellipsis, style = words(16, true, Palette.textPrimary))
            }
        }
    }
}

/** The room a tick takes in the list of places. */
internal const val TICK_SLOT_DP = 28

/** The song playing: a pinch on it opens the player, and beside it are pause and next. */
@Composable
private fun SongPill(state: AppState) {
    val song = Music.current ?: return
    Row(Modifier.height(52.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f)).padding(start = 6.dp, end = 4.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(50)).clickable(onClickLabel = "Now Playing") { state.push(Screen.NowPlaying) }.padding(end = 8.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            AlbumArt(cover(song, state.server, 120), Modifier.size(40.dp), 20.dp)
            Column(Modifier.width(150.dp)) {
                Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = words(14, true, Palette.textPrimary))
                Text(song.artistLine, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 12.sp, color = Palette.textSecondary))
            }
        }
        TabPill(Way(PlayPause.word, PlayPause.icon) { Music.toggle() }, named = false)
        TabPill(Way("Next", Icons.Default.SkipNext) { Music.next() }, named = false)
    }
}
