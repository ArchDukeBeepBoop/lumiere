package app.lumiere.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Screen
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.hideFromContinueWatching
import app.lumiere.android.downloads.letGo
import app.lumiere.android.downloads.save
import app.lumiere.android.list
import app.lumiere.android.mark
import app.lumiere.android.music.MusicMenu
import app.lumiere.android.music.isMusic
import app.lumiere.android.notInterested
import app.lumiere.android.playSeries
import app.lumiere.android.remote.RemoteClient
import app.lumiere.android.star

/** A card's actions on a long press: the title lifted out above the page, the actions in a list under it. */
@Composable
fun PhoneActions(state: AppState) {
    val item = state.actionsFor
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(item?.id) { if (item != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    if (item != null) BackHandler { state.actionsFor = null }

    AnimatedVisibility(item != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Palette.overPage)
            .clickable(remember { MutableInteractionSource() }, null) { state.actionsFor = null })
    }
    AnimatedVisibility(item != null, enter = scaleIn(initialScale = 0.88f) + fadeIn(),
        exit = scaleOut(targetScale = 0.92f) + fadeOut(), modifier = Modifier.fillMaxSize()) {
        val shown = remember { mutableStateOf(item) }
        if (item != null) shown.value = item
        shown.value?.let { Menu(state, it) }
    }
}

@Composable
private fun Menu(state: AppState, item: Item) {
    if (item.isMusic) return MusicMenu(state, item)
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val context = LocalContext.current
    val tv = remember { if (Flavor.isRemote) RemoteClient.lastTv(context)?.removePrefix("Lumiere on ") else null }
    fun close() { state.actionsFor = null }
    /** [work], going on once the menu has closed. */
    fun act(work: suspend () -> Unit) { close(); state.act(work) }

    val groups = buildList {
        add(buildList {
            if (item.isPlayable) add(MenuEntry(if (item.positionTicks > 0) "Resume" else "Play", Icons.Default.PlayArrow) {
                close(); state.push(Screen.Player(item.id, null)) })
            if (item.isSeries) add(MenuEntry("Play", Icons.Default.PlayArrow) { close(); state.playSeries(item) })
            if (item.isPlayable && item.positionTicks > 0) add(MenuEntry("Play from Beginning", Icons.Default.Replay) {
                close(); state.push(Screen.Player(item.id, 0.0)) })
            if (tv != null && (item.isPlayable || item.isSeries)) add(MenuEntry("Play on $tv", Icons.Default.SettingsRemote) {
                close(); RemoteClient.playOnTv(item.id, null); state.push(Screen.Remote) })
            if (item.isEpisode && item.seriesId != null) add(MenuEntry("Go to ${item.seriesName ?: "Show"}", Icons.Default.Tv) {
                close(); state.push(Screen.Detail(item.seriesId)) })
            if (state.top != Screen.Detail(item.id)) add(MenuEntry("Details", Icons.Default.Info) { close(); state.push(Screen.Detail(item.id)) })
        })
        add(buildList {
            if (item.isPlayable || item.isSeries) add(MenuEntry(if (item.played) "Mark as Unwatched" else "Mark as Watched",
                if (item.played) Icons.Outlined.RemoveCircleOutline else Icons.Default.CheckCircle) {
                act { state.mark(listOf(item), !item.played) }
            })
            if (!state.roomOpen && (item.isPlayable || item.isSeries) && item.positionTicks == 0L) {
                val inList = item.id in state.settings.watchlist
                add(MenuEntry(if (inList) "Remove from Up Next" else "Add to Up Next", if (inList) Icons.Default.Check else Icons.Default.Add) {
                    close(); state.list(item, !inList)
                })
            }
            add(MenuEntry(if (item.favorite) "Remove from Favourites" else "Add to Favourites",
                if (item.favorite) Icons.Default.StarBorder else Icons.Default.Star) {
                act { state.star(item, !item.favorite) }
            })
            if (item.isPlayable) state.downloads.find(item.id).let { saved ->
                add(if (saved == null) MenuEntry("Download", Icons.Default.Download) { act { state.save(item) } }
                    else MenuEntry("Remove Download", Icons.Default.Delete) { close(); state.letGo(saved) })
            }
            if (item.isSeries) add(MenuEntry("Keep Episodes Ready…", Icons.Default.Download) { close(); state.push(Screen.SavedShow(item)) })
        })
        add(buildList {
            if (item.positionTicks > 0) add(MenuEntry("Hide from Up Next", Icons.Default.VisibilityOff) {
                act { server.hideFromContinueWatching(item.id); state.changes++; Notice.show("Hidden from Up Next") }
            })
            add(MenuEntry("Edit Details", Icons.Default.Edit) { close(); state.push(Screen.Edit(item.id)) })
            add(MenuEntry("Not Interested", Icons.Outlined.Block) {
                close(); state.notInterested(item)
            })
        })
    }

    MenuList(groups) { Preview(state, item) }
}

/** What is held, drawn by [above], and what can be done with it. */
@Composable
internal fun MenuList(groups: List<List<MenuEntry>>, above: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        above()
        if (groups.isNotEmpty()) Spacer(Modifier.height(14.dp))
        Column(Modifier.width(270.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceRaised)) {
            groups.filter { it.isNotEmpty() }.forEachIndexed { g, entries ->
                if (g > 0) Box(Modifier.fillMaxWidth().height(7.dp).background(Color.Black.copy(alpha = 0.35f)))
                entries.forEachIndexed { i, e ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
                    Row(Modifier.fillMaxWidth().clickable(onClick = e.run).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val colour = if (e.red) Palette.danger else Color.White
                        Text(e.label, style = IosType.body, color = colour, modifier = Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Icon(e.icon, null, tint = colour, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** The title held up above its menu: its still or poster, its name. */
@Composable
private fun Preview(state: AppState, item: Item) {
    val server = state.server ?: return
    val wide = item.isEpisode || item.positionTicks > 0 || item.backdropTag != null
    Column(Modifier.width(if (wide) 300.dp else 180.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surface)) {
        Cover(imageFor(item, server, if (wide) CardShape.Wide else CardShape.Poster, 600), item.name,
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f).background(Palette.surfaceRaised), large = true)
        Column(Modifier.padding(12.dp)) {
            if (item.isEpisode) IosCaption(listOfNotNull(item.seriesName, item.episodeLabel).joinToString(" · "))
            Text(item.name, style = IosType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.overview?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
    }
}
