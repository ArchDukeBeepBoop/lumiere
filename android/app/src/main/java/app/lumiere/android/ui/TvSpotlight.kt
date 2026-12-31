package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import app.lumiere.android.detailOf
import app.lumiere.android.list
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.Music
import app.lumiere.android.music.cover
import app.lumiere.android.resume
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.delay

/** In the headset there is colour behind the page, and the spotlight's picture hangs in a frame. Settings can put the picture behind it, as on a TV. */
private val AppState.onColour: Boolean get() = Flavor.quest && !settings.questArtBackdrop

/** [title]'s picture, behind the whole page while it is [shown]. [next] is fetched while it is still to come. */
@Composable
internal fun SpotlightPicture(state: AppState, server: Server, title: Item?, next: Item?, shown: Boolean) {
    val context = LocalContext.current
    // What opens over the page takes on the picture's colour.
    LaunchedEffect(title?.id) {
        delay(400)
        if (title != null) tryTo { Ambient.learn(context, imageFor(title, server, CardShape.Wide, 64)) }
    }
    if (state.onColour) {
        LaunchedEffect(title?.id) { title?.let { ArtColour.of(server, it) }?.let { QuestGround.tint = QuestGround.glowOf(it) } }
        return
    }
    LaunchedEffect(next?.id) {
        next?.let { imageFor(it, server, CardShape.Wide, 1920) }?.let { Coil.imageLoader(context).enqueue(ImageRequest.Builder(context).data(it).build()) }
    }
    val alpha = animateFloatAsState(if (shown) 1f else 0f, tween(Motion.ms(400)), label = "spotlight")
    val there by remember { derivedStateOf { alpha.value > 0f } }
    val tall = state.heroShare
    // In the private room the page's own ground shows under it, with its damask. That takes a layer, which the other Home does without.
    val ends = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0.35f * tall to Color.Black, 0.66f * tall to Color.Transparent), blendMode = BlendMode.DstIn)
    }
    if (there) Box(Modifier.fillMaxSize().clipToBounds().graphicsLayer { this.alpha = alpha.value }.then(if (state.roomOpen) ends else Modifier)) {
        val near = drift(1f, 1.06f, 14_000)
        Crossfade(title?.let { imageFor(it, server, CardShape.Wide, 1920) }, animationSpec = tween(Motion.ms(900)), label = "picture") {
            if (it != null) Cover(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = near.value; scaleY = near.value }, large = true)
        }
        if (title != null && shown && !state.tvMenuOpen) BannerPreview(state, title, server)
        // Dark at the left for the words, and gone into the ground where the first row begins.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.55f to Color.Transparent)))
        if (!state.roomOpen) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 0.55f to Palette.canvas.copy(alpha = 0.75f), 0.66f to Palette.canvas)))
    }
}

private enum class Spot { Play, Info, Song }

/**
 * The words of the spotlight's [title], number [at] of [count], and what can be done with it. [turn] goes to the one before or
 * after: with Left from Play, Right from More Info, and by itself while it is [resting]. [news] stands at its foot.
 */
@Composable
internal fun Spotlight(state: AppState, server: Server, title: Item, at: Int, count: Int, news: String?, resting: Boolean, play: FocusRequester,
                       modifier: Modifier, turn: (Int) -> Unit) {
    val song = Music.current?.takeIf { Music.isPlaying && !Flavor.quest }
    val cover = remember { FocusRequester() }
    var on by remember { mutableStateOf<Spot?>(null) }
    fun Modifier.tells(spot: Spot) = onFocusChanged { if (it.hasFocus) on = spot else if (on == spot) on = null }
    // With the remote on Play or More Info the title is being read.
    LaunchedEffect(title.id, count, resting, on) {
        if (resting && count > 1 && on != Spot.Play && on != Spot.Info) { delay(8_000); turn(1) }
    }

    Box(modifier.fillMaxWidth().onPreviewKeyEvent { e ->
        val key = e.nativeKeyEvent
        if (key.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (key.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> (on == Spot.Play && count > 1).also { if (it) turn(-1) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> (on == Spot.Info && count > 1).also { if (it) turn(1) }
            KeyEvent.KEYCODE_DPAD_UP -> when {
                song != null && on != Spot.Song -> runCatching { cover.requestFocus() }.isSuccess
                // The headset's tabs are above the page, where the remote goes by itself.
                Flavor.quest -> false
                else -> { state.tvMenuOpen = true; true }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> on == Spot.Song && runCatching { play.requestFocus() }.isSuccess
            else -> false
        }
    }) {
        if (state.onColour) HeroArt(title, server, Modifier.align(Alignment.CenterEnd).padding(end = TvSpace.margin, top = 40.dp).fillMaxWidth(0.56f))
        if (state.roomOpen) Text("Private Room", Modifier.align(Alignment.TopStart).padding(start = TvSpace.margin, top = 28.dp)
            .background(Palette.accent, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge, color = Palette.onAccent)
        // At the right: on the left the title's name reaches as high as this.
        if (song != null) Box(Modifier.align(Alignment.TopEnd).padding(end = TvSpace.margin, top = 28.dp)) {
            SongBanner(song, server, Modifier.focusRequester(cover).tells(Spot.Song)) { state.push(Screen.NowPlaying) }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = TvSpace.margin, bottom = 30.dp).widthIn(max = 420.dp), Arrangement.spacedBy(10.dp)) {
            // The private room's is lower, and has no room for the story.
            val low = state.heroShare < 0.85f
            TitleLogo(title, server, Modifier.height(if (low) 48.dp else 72.dp).widthIn(max = 300.dp), 900) {
                Text(title.heading, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TvType.display.copy(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 16f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(whatItIs(title), Modifier.weight(1f, fill = false), style = TvType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                badgesOf(title).forEach { Badge(it) }
            }
            title.overview?.takeUnless { low }?.let { Text(it, Modifier.widthIn(max = 380.dp), style = TvType.body, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                PlayCapsule(playWords(title), Modifier.focusRequester(play).tells(Spot.Play)) { state.resume(title) }
                if (!state.roomOpen && title.positionTicks == 0L) {
                    val listed = title.id in state.settings.watchlist
                    RoundButton(if (listed) Icons.Default.Check else Icons.Default.Add, if (listed) "In Up Next" else "Add to Up Next") { state.list(title, !listed) }
                }
                RoundButton(Icons.Outlined.Info, "More Info", Modifier.tells(Spot.Info)) { state.push(detailOf(title)) }
            }
        }
        if (news != null) Text(news, Modifier.align(Alignment.BottomStart).padding(start = TvSpace.margin, bottom = 2.dp), style = TvType.meta, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        PageDots(count, at, Modifier.align(Alignment.BottomEnd).padding(end = TvSpace.margin, bottom = 44.dp))
    }
}

/** What is playing, over the spotlight. [modifier] is for its cover, which opens the player. */
@Composable
private fun SongBanner(song: Item, server: Server, modifier: Modifier, onOpen: () -> Unit) {
    Row(Modifier.frosted().padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        AlbumArt(cover(song, server, 160), modifier.size(64.dp).focusCard(onClick = onOpen), name = song.name)
        Column(Modifier.widthIn(max = 320.dp).padding(end = 8.dp)) {
            Text("Now Playing", style = MaterialTheme.typography.labelMedium, color = Palette.accent)
            Text(song.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artistLine, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
