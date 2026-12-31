package app.lumiere.android.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.PrefNames
import app.lumiere.android.api.Item
import app.lumiere.android.ui.IosType
import kotlinx.coroutines.delay

/** The player's own controls over the picture: the TV's transport and pause screen, or the phone's. They hear the remote unless something is asking. */
@Composable
internal fun Controls(film: Film, transport: Transport) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val shows = transport.visible
    LaunchedEffect(transport) { while (true) { transport.read(); delay(250) } }
    LaunchedEffect(shows, transport.touched, transport.scrubbing, transport.moving, transport.zone, film.over) {
        if (!shows) transport.zone = -1
        val idle = transport.scrubbing == null && transport.moving && film.over == null
        // Longer with the remote on a button: someone is choosing.
        if (shows && idle) { delay(if (transport.zone >= 0) 10_000 else if (film.isTv) 5_000 else 4_000); transport.visible = false }
    }
    LaunchedEffect(transport.playing, transport.touched, transport.scrubbing, film.asking) {
        transport.resting = false
        // Only a pause someone chose: a film still loading is not playing either.
        val paused = film.loaded && !film.player.playWhenReady && transport.scrubbing == null
        if (film.isTv && paused && !film.asking) { delay(6_000); transport.visible = false; transport.resting = true }
    }
    LaunchedEffect(transport.jump) { if (transport.jump != null) { delay(900); transport.jump = null } }
    // The remote rests on the whole player, which steers the bar, its buttons and what is offered itself (Transport).
    LaunchedEffect(film.asking) { if (!film.asking) focus.requestFocus() }
    // On a phone Back hides the controls first. A TV's is a key of its own, but from Android 16 on it comes here instead.
    BackHandler(enabled = !film.asking && (film.isTv || shows && transport.moving)) { if (film.isTv) transport.back() else transport.visible = false }

    // The Quest has the TV's layout and a pointer, so a tap on the picture shows the controls there too.
    val touch = if (film.asking || film.isTv && !Flavor.quest) Modifier else Modifier.gestures(context, transport, film.state.settings)
    Box(Modifier.fillMaxSize().focusRequester(focus).focusable()
        .onPreviewKeyEvent { !film.asking && transport.key(it.nativeKeyEvent) }.then(touch)) {
        if (film.isTv) {
            AnimatedVisibility(transport.resting, enter = fadeIn(tween(Motion.ms(600))), exit = fadeOut(tween(Motion.ms(200)))) { PauseScreen(film.item) }
            // Not while the file has yet to come: its title is in the middle then.
            AnimatedVisibility(transport.up && (film.seen || !film.waiting), enter = fadeIn(tween(Motion.ms(200))) + slideInVertically(tween(Motion.ms(200))) { it / 40 },
                exit = fadeOut(tween(Motion.ms(300)))) {
                TvTransport(film.item, transport, film.player.playbackParameters.speed, lift = if (film.over is Over.Tabs) TabsHeight else 0.dp)
            }
        } else {
            AnimatedVisibility(shows && film.over != Over.Episodes && !film.questioned, enter = fadeIn(), exit = fadeOut()) { PhoneChrome(film, transport) }
            transport.jump?.let { Jumped(it, Modifier.align(Alignment.Center)) }
        }
        OfferCard(film, lit = !shows)
        Waiting(film, round = !film.isTv && shows && film.loaded)
        when (val over = film.over) {
            is Over.Tabs -> TvTabs(film, over.tab)
            is Over.Menu -> TvMenu(film, over.kind)
            Over.Options -> PhoneSettingsSheet(film)
            Over.Episodes -> EpisodeStrip(film)
            Over.Devices -> PhoneDevicesSheet(film)
            else -> Questions(film)
        }
    }
}

/** One of the TV's menus. While the size or look of the subtitles is chosen, with a sample of the one the remote is on. */
@Composable
private fun BoxScope.TvMenu(film: Film, kind: String) {
    var list by remember { mutableStateOf<String?>(null) }
    var row by remember { mutableStateOf<String?>(null) }
    TvPopover(kind, { film.menu(kind) }, onAt = { l, r -> list = l; row = r }) { film.over = null }
    if (kind != "Subtitles" || list != "Size" && list != "Look") return
    val prefs = film.state.settings
    fun List<String>.at(chosen: Int) = indexOf(row).takeIf { it >= 0 } ?: chosen
    SubtitleStyle.Sample(PrefNames.SIZES.at(prefs.subtitleSize), PrefNames.LOOKS.at(prefs.subtitleStyle),
        Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 190.dp).widthIn(max = 500.dp))
}

/** On a phone, in the middle of the picture: how far a double tap or a key went. */
@Composable
private fun Jumped(jump: Jump, modifier: Modifier) {
    Row(modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        jump.symbol?.let { Icon(it, null, Modifier.size(20.dp), tint = Color.White) }
        Text(jump.text, style = IosType.title, color = Color.White)
    }
}

/** The chapter at a point in the film, where chapters have names of their own. */
internal fun chapterAt(item: Item?, seconds: Float): String? =
    item?.chapters?.lastOrNull { it.startSeconds <= seconds }?.name?.takeIf { it.isNotBlank() && !it.startsWith("Chapter") }
