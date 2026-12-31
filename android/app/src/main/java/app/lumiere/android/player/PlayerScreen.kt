package app.lumiere.android.player

import android.view.View
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import app.lumiere.android.AppState
import app.lumiere.android.Diagnostics
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.Prefs
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.is3D
import app.lumiere.android.ui.Ambient
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.imageFor
import coil.Coil
import kotlinx.coroutines.delay

/** A title playing, full screen. The device plays the file itself, over the home network: the Mac converts at most its sound. */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreen(state: AppState, asked: Screen.Player) {
    val server = state.server ?: return
    val prefs = state.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalFormFactor.current.isTv
    // The view first: libass draws into its subtitle layer, so the player is built around it.
    val view = remember { PlayerView(context).apply { keepScreenOn = true; useController = false; defaultFocusHighlightEnabled = false } }
    val film = remember {
        val mode = Playback.subtitleMode(prefs.burnsInSubtitles, Theater.enabled, refused = !asked.burnsIn)
        Film(state, server, asked, Playback.build(context, server, view.subtitleView!!, mode), scope, isTv)
    }
    val transport = remember { Transport(film) }

    if (!isTv) VideoSession(film)
    BrightLamp(prefs.lampBright && !Flavor.quest)
    RemoteHold(film)
    AsItPlays(film)
    LaunchedEffect(Unit) { film.load() }

    val raised = isTv && transport.up
    LaunchedEffect(prefs.subtitleSize, prefs.subtitleStyle, prefs.fillsScreen, prefs.subtitleLift, raised) { SubtitleStyle.apply(view, prefs, raised) }
    // Behind a menu, the tabs or the pause screen each new line would flash through. In the theater the room draws them.
    val aside = Theater.enabled || isTv && (film.over is Over.Menu || film.over is Over.Tabs || transport.resting)
    LaunchedEffect(aside) { view.subtitleView?.visibility = if (aside) View.INVISIBLE else View.VISIBLE }

    // What is offered comes with the controls out of the way, so that one press takes it. Not from under someone choosing a button.
    LaunchedEffect(film.offer) { if (isTv && film.offer != null && transport.zone < 0) transport.visible = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Picture(film, view)
        // Too small a window for anything but the picture.
        if (!PictureInPicture.inPip) Controls(film, transport)
        if (isTv && !Flavor.quest) ThreeDNote(film)
    }

    DisposableEffect(film) {
        val decoders = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, name: String, at: Long, took: Long) = Diagnostics.note("video decoder $name")
            override fun onAudioDecoderInitialized(t: AnalyticsListener.EventTime, name: String, at: Long, took: Long) = Diagnostics.note("audio decoder $name")
            override fun onDroppedVideoFrames(t: AnalyticsListener.EventTime, dropped: Int, elapsed: Long) {
                if (dropped >= 10) Diagnostics.note("dropped $dropped frames in $elapsed ms")
            }
        }
        film.player.addListener(film.events)
        film.player.addAnalyticsListener(decoders)
        view.player = film.player
        PictureInPicture.player = film.player
        // The film gets the memory: the pictures held for the screens behind it go.
        Coil.imageLoader(context).memoryCache?.clear()
        onDispose {
            PictureInPicture.player = null
            // The view first, with its last frame: the player gone before it left that frame on the screen.
            view.player = null
            film.player.clearVideoSurface()
            film.close()
        }
    }
    // Last, so that the room lets go of the film before the player does.
    TheaterLink(film, view)
}

/** What goes on while it plays: its place told, its sound kept to the settings, and what follows it made ready. */
@Composable
private fun AsItPlays(film: Film) {
    val context = LocalContext.current
    val state = film.state
    val prefs = state.settings
    val item = film.item
    DisposableEffect(film) {
        // This show's own subtitle size and fit, for as long as it is up.
        onDispose { prefs.showing = null; Ambient.colour = null }
    }
    LaunchedEffect(film) {
        var ticks = 0
        while (true) {
            delay(500)
            film.reached()
            if (++ticks % 20 == 0) film.progress()
            if (SleepTimer.ran()) film.sleep()
        }
    }
    LaunchedEffect(film) {
        val sound = Sound()
        try { while (true) { sound.follow(film.player, prefs); delay(2_000) } } finally { sound.release() }
    }
    LaunchedEffect(film.waiting) { film.countWait() }
    LaunchedEffect(film.seen) { if (film.seen && !film.isOwn) film.handOn.find() }
    LaunchedEffect(film.offer) { film.countDown(film.offer) }
    LaunchedEffect(item?.id) {
        if (item == null) return@LaunchedEffect
        // Another title than the queue's ends the queue.
        if (PlayQueue.items.none { it.id == item.id }) PlayQueue.items = emptyList()
        // It has begun, so Continue Watching has it, and the list made by hand lets it go.
        prefs.setQueued(item.id, false)
        item.seriesId?.let { prefs.setQueued(it, false) }
        prefs.showing = item.seriesId?.let { Prefs.Showing(it) }
        if (!film.isOwn) Ambient.learn(context, imageFor(item, film.server, CardShape.Wide, 64))
        state.keepNextReady(item)
    }
    // Into the credits counts as watched, though the rest is never seen.
    LaunchedEffect(item?.id, film.moment.watched) { if (film.moment.watched) film.watched() }
    val next = film.next?.takeIf { film.moment.credits && !film.isOwn }
    LaunchedEffect(next?.id) { if (next != null) Playback.warm(film.server, state.session?.userId.orEmpty(), next) }
}

/** The picture, its title over black until the first frame, and its tone. In the credits, with the next episode offered, it steps back into a corner. */
@Composable
private fun BoxScope.Picture(film: Film, view: PlayerView) {
    val item = film.item
    // Laid out smaller rather than scaled: a video's surface ignores scaling.
    val size by animateFloatAsState(if (film.isTv && film.offer is Offer.Next) 0.42f else 1f, tween(Motion.ms(450)), label = "credits")
    val inset = (32 * (1 - size) / 0.58f).dp
    AndroidView({ view }, Modifier.align(Alignment.TopStart).padding(start = inset, top = inset).fillMaxSize(size))
    val veil by animateFloatAsState(if (film.seen) 0f else 1f, tween(Motion.ms(400)), label = "veil")
    if (veil > 0f) Box(Modifier.matchParentSize().graphicsLayer { alpha = veil }.background(Color.Black), contentAlignment = Alignment.Center) {
        if (film.isTv && item != null && film.problem == null) Column(Modifier.padding(bottom = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(item.heading, style = TvType.title)
            item.episodeLine?.let { Text(it, style = TvType.meta) }
        }
    }
    // Laid over it: the video itself can only be recoloured by effects that refuse 10-bit files. Only a projector has a lamp to correct.
    if (!Flavor.tv) return
    val prefs = film.state.settings
    val tone = if (prefs.filmsWarm && item?.type == "Movie") 1 else prefs.pictureTone
    if (tone != 0) Box(Modifier.matchParentSize().background(Palette.tone(tone)))
}

/** A 3D film's reminder, for its first seconds. */
@Composable
private fun BoxScope.ThreeDNote(film: Film) {
    var shows by remember { mutableStateOf(false) }
    val item: Item? = film.item
    LaunchedEffect(item?.id) { if (item != null && film.state.is3D(item)) { shows = true; delay(6_000); shows = false } }
    if (shows) Text("3D film. Turn on the projector's 3D mode, side by side.", Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 8.dp), color = Color.White)
}
