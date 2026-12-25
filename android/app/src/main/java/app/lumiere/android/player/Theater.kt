package app.lumiere.android.player

import android.os.SystemClock
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.ui.PlayerView
import app.lumiere.android.OpenApp
import app.lumiere.android.api.Chapter
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.imageFor
import kotlin.math.round

/**
 * The Quest's theater: a film plays on a screen of its own in the room, a video layer the headset draws directly. The
 * player asks for one with [request] once the picture's size is known, the room hands back its [surface], and the
 * player draws there until the film ends. Off everywhere but the Quest.
 */
object Theater {
    /** Set by the theater (app/src/quest's LumiereSpace). */
    @Volatile var enabled = false

    /** The screen a film wants: its picture's size, for the shape, and which file it is, to tell 3D, 180° and 360° apart. */
    data class Request(val width: Int, val height: Int, val itemId: String = "", val name: String = "")

    var request by mutableStateOf<Request?>(null)
    var surface by mutableStateOf<Surface?>(null)

    /** A film is on the theater's screen now. */
    val active: Boolean get() = request != null

    /** The film's captions, drawn under its screen rather than in the window. */
    var cues by mutableStateOf<List<Cue>>(emptyList())

    /** A button the room adds to the film's bar (TV Mode): its label and what it does. */
    var barButton by mutableStateOf<Pair<String, () -> Unit>?>(null)

    /** The player asks something in its window (a menu, a question, an error), so the window shows. */
    var chromeUp by mutableStateOf(false)

    /** The film's player, for the room's bar. */
    var player by mutableStateOf<Player?>(null)

    /** The film's own time. The player's position is wrong for audio the server converts, whose stream starts where it was asked to. */
    internal var clock by mutableStateOf<Clock?>(null)

    /** What is playing, for the room's Info tab, its pause card and the bar's line. */
    data class Info(val title: String, val facts: String, val story: String?, val chapters: List<Chapter> = emptyList(), val still: String? = null)
    var info by mutableStateOf<Info?>(null)

    /** Skip Intro, Skip Credits or the next episode, offered now: its words and what it does. */
    var offer by mutableStateOf<Pair<String, () -> Unit>?>(null)

    /** Out of the film, to the page it was opened from ([leave]) or Home ([home]). With hands alone nothing else leaves a film. */
    var leave by mutableStateOf<(() -> Unit)?>(null)
    var home by mutableStateOf<(() -> Unit)?>(null)

    /** The film is of a private library, or can't be told not to be. Closed as the headset comes off: LumiereSpace. */
    internal var isPrivate: () -> Boolean = { false }

    /** The player's own menus, "Audio", "Subtitles" or "More", for the room to show its own way. */
    internal var entries: ((String) -> List<Entry>)? = null

    /** The room's own rows in the More menu while a film plays. */
    internal var menu: (() -> List<Entry>)? = null

    /** The film has gone, and all it put here with it. */
    internal fun letGo() {
        request = null; cues = emptyList(); chromeUp = false
        player = null; clock = null; info = null; offer = null; entries = null; leave = null; home = null
        isPrivate = { false }
    }

    /**
     * A picture's width as it is shown, its pixels' own shape applied ([pixelRatio], Media3's pixelWidthHeightRatio):
     * a DVD's 720 × 480 is 4:3 or 16:9, never the 3:2 its pixels count.
     */
    fun shownWidth(width: Int, pixelRatio: Float): Int =
        if (width <= 0 || !pixelRatio.isFinite() || pixelRatio <= 0f) width else round(width * pixelRatio).toInt()
}

/**
 * Gives the film to the room while the theater is open: its picture, once its shape is known, and what the room's bar, menus
 * and pause card show and do.
 */
@Composable
internal fun TheaterLink(film: Film, view: PlayerView) {
    if (!Theater.enabled) return
    val player = film.player
    var size by remember { mutableStateOf(player.videoSize) }
    DisposableEffect(film) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { size = videoSize }
            override fun onCues(cueGroup: CueGroup) { Theater.cues = cueGroup.cues }
        }
        player.addListener(listener)
        Theater.player = player
        Theater.clock = film.clock
        Theater.leave = film::leave
        Theater.isPrivate = { film.item == null || film.isPrivate }
        // Home is the lobby's window's to show: it is asked for here, and answered once the theater has closed.
        Theater.home = { OpenApp.homeAsked = SystemClock.elapsedRealtime(); film.leave() }
        Theater.entries = { kind -> film.menu(kind) + if (kind == "More") Theater.menu?.invoke().orEmpty() else emptyList() }
        onDispose { player.removeListener(listener); Theater.letGo() }
    }
    val item = film.item
    // Once the picture's size is known, so that the screen is made once, at its shape.
    LaunchedEffect(item?.id, size) {
        Theater.request = if (item == null || size.width <= 0 || size.height <= 0) null
            else Theater.Request(Theater.shownWidth(size.width, size.pixelWidthHeightRatio), size.height, item.id, item.name)
    }
    LaunchedEffect(item) { Theater.info = item?.let { infoOf(it, film.server) } }
    LaunchedEffect(film.asking) { Theater.chromeUp = film.asking }
    val offer = film.offer
    val counting = film.counting
    LaunchedEffect(offer, counting) { Theater.offer = offer?.let { it.label + (counting?.let { s -> " · $s" } ?: "") to film::take } }

    val surface = Theater.surface
    var inRoom by remember { mutableStateOf(false) }
    LaunchedEffect(surface) {
        if (surface != null) player.setVideoSurface(surface)
        // The room has taken its screen away: back to the window's own.
        else if (inRoom) { view.player = null; view.player = player }
        inRoom = surface != null
    }
}

private fun infoOf(item: Item, server: Server) = Theater.Info(item.heading,
    listOfNotNull(item.episodeLine, item.year?.toString(), item.officialRating, item.length, item.genres.take(3).joinToString(", ").ifEmpty { null }).joinToString("  ·  "),
    item.overview, item.chapters, imageFor(item, server, CardShape.Wide, 640))
