package app.lumiere.android.spatial

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.lumiere.android.player.Theater
import app.lumiere.android.player.offersPlay
import app.lumiere.android.player.toggle
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import kotlinx.coroutines.delay

/**
 * The film's controls, one glass bar low before you. Any button or pinch brings it up. It stays while you point at it, while
 * the film is paused, and while it has something to tell or offer, then fades. A faded bar's first press only brings it up.
 * Menus open above it (BarMenu), and it steps aside for Where to Watch and for the player's questions.
 */
object FilmBar {
    /** The panel's width in the room, [ASPECT] times its height. */
    const val WIDTH_M = 0.62f
    const val ASPECT = 4.8f
    const val WIDTH_DP = 960f
    private const val SHOWS_MS = 4000L

    private var until by mutableLongStateOf(0L)
    /** The film or episode; set by the stage. */
    var title by mutableStateOf("")

    /** Up for a few seconds more, and at once: a fingertip presses soon after it comes near, and a faded bar only wakes. */
    fun wake() { until = System.currentTimeMillis() + SHOWS_MS; if (!covered()) up = true }

    /** Something open over the film that the bar steps aside for. */
    fun covered(): Boolean = Theater.chromeUp || PlacePicker.open

    fun shown(playing: Boolean, now: Long, until: Long, covered: Boolean): Boolean = !covered && (!playing || now < until)

    internal var up by mutableStateOf(true)
    /** Showing now, not faded. */
    val isUp: Boolean get() = up

    /** The screen's own controls: [seats] null where the place fixes your seat, [sizes] null where it fixes the screen. */
    class Screen(val seats: List<String>?, val seat: Int, val sizes: List<String>?, val size: Int,
                 val setSeat: (Int) -> Unit, val setSize: (Int) -> Unit,
                 val recline: Int = 0, val setRecline: (Int) -> Unit = {})
    var screen by mutableStateOf<Screen?>(null)
    /** Brings the screen and bar back before you; set by the stage. */
    var resetView: () -> Unit = {}

    /** The bar shows Seat and Size instead of the transport, until Done. */
    private var choosing by mutableStateOf(false)

    /** The theater is closing: nothing of this film is kept for the next. */
    fun close() { title = ""; screen = null; resetView = {}; choosing = false }

    /** The time shown: where letting go of the line would land, while it's held. */
    fun timeAt(scrub: Float?, pos: Long, dur: Long): Long = if (scrub == null || dur <= 0) pos else (scrub * dur).toLong()

    @Composable
    fun Panel() {
        val player = Theater.player
        var pos by remember { mutableLongStateOf(0L) }
        var dur by remember { mutableLongStateOf(0L) }
        var playing by remember { mutableStateOf(true) }
        // False while the film buffers: the bar stays up then, saying so.
        var moving by remember { mutableStateOf(true) }
        var vol by remember { mutableFloatStateOf(1f) }
        var volBefore by remember { mutableFloatStateOf(1f) }
        var buffered by remember { mutableFloatStateOf(0f) }
        var scrub by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(player) {
            while (true) {
                player?.let {
                    // The film's own time (Clock): the player's is wrong for audio the server converts.
                    val c = Theater.clock
                    pos = if (c != null) (c.now() * 1000).toLong() else it.currentPosition
                    dur = if (c != null) (c.duration() * 1000).toLong() else it.duration.coerceAtLeast(0L)
                    playing = !it.offersPlay; moving = it.isPlaying; vol = it.volume
                    buffered = BarTime.buffered(((c?.offset ?: 0.0) * 1000).toLong(), it.bufferedPosition, dur)
                }
                if (BarMenu.kind != null || Theater.offer != null || Notice.current != null) wake()
                up = shown(moving, System.currentTimeMillis(), until, covered())
                delay(250)
            }
        }
        val alpha by animateFloatAsState(if (up) 1f else 0f, label = "bar")
        val chapters = Theater.info?.chapters.orEmpty()
        val ticks = remember(chapters, dur) { BarTime.ticks(chapters, dur) }
        Column(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }.glass(Glass.BAR_DP)
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(); wake() } } }
                .padding(horizontal = 28.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (choosing) { Choosing(screen); return@Column }
            Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
                Theater.leave?.let { Key(Symbols.chevronLeft, "Back", compact = true, onClick = it) }
                Theater.home?.let { Key(Symbols.home, "Home", compact = true, onClick = it) }
                Title(scrub?.let { BarTime.chapterAt(chapters, timeAt(it, pos, dur)) }, Modifier.weight(1f).padding(start = 8.dp))
                if (playing && !moving) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Palette.accent, strokeWidth = 2.dp)
                    Text("Loading", Modifier.padding(start = 10.dp, end = 20.dp), style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
                }
                VolumeControl(vol, live = { up }, onMiss = ::wake,
                    onToggle = { if (up) { val (v, b) = Volume.toggled(vol, volBefore); vol = v; volBefore = b; player?.volume = v }; wake() },
                    onMove = { f -> vol = f; player?.volume = f; wake() })
            }
            ScrubRow(pos, dur, scrub, buffered, ticks, live = { up && dur > 0 }, onMiss = ::wake,
                onMove = { f -> scrub = f; wake() }, onCancel = { scrub = null },
                onDone = { f -> scrub = null; pos = (f * dur).toLong(); seek(player, f * dur / 1000.0); wake() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Key(Symbols.info, "Info") { BarMenu.open("Info") }
                Key(Symbols.audio, "Audio") { BarMenu.open("Audio") }
                Key(Symbols.subtitles, "Subtitles") { BarMenu.open("Subtitles") }
                Spacer(Modifier.weight(1f))
                Key(Symbols.skipBack, "Back 10 Seconds") { seek(player, (pos - 10_000).coerceAtLeast(0) / 1000.0) }
                Key(if (playing) Symbols.pause else Symbols.play, if (playing) "Pause" else "Play", big = true) {
                    player?.toggle()
                }
                Key(Symbols.skipForward, "Forward 10 Seconds") { seek(player, (pos + 10_000) / 1000.0) }
                Spacer(Modifier.weight(1f))
                Theater.offer?.let { (label, act) -> Pill(label, on = true, onClick = act) }
                Pill(PlacePicker.current().label, Modifier.widthIn(max = 200.dp), opens = true) { PlacePicker.open = true }
                Pill("Screen") { choosing = true }
                Key(Symbols.more, "More") { BarMenu.open("More") }
            }
        }
    }

    /** The film's title, and the [chapter] under a held line. A notice takes its place while it stands: the window that shows notices is hidden. */
    @Composable
    private fun Title(chapter: String?, modifier: Modifier) {
        val main = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary)
        val quiet = TextStyle(fontSize = 15.sp, color = Palette.textSecondary)
        val notice = Notice.current
        if (notice != null) Column(modifier) {
            Text(notice.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = main)
            notice.detail?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = quiet.copy(fontSize = 14.sp)) }
        } else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = main)
            if (chapter != null) Text("  ·  $chapter", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = quiet.copy(fontWeight = FontWeight.Medium))
        }
    }

    /** The screen's own controls in place of the transport: Seat and Size where the place leaves them to you, Reset View, TV Mode, and leaning back. */
    @Composable
    private fun Choosing(s: Screen?) {
        val quiet = TextStyle(fontSize = 15.sp, color = Palette.textSecondary)
        Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Seat", Modifier.width(64.dp), style = quiet)
            s?.seats?.forEachIndexed { i, n -> Pill(n, on = i == s.seat) { s.setSeat(i) } }
                ?: Text(if (s == null) "The film is all round you" else "Set by this place", style = quiet)
            Spacer(Modifier.weight(1f))
            Pill("Reset View") { resetView() }
            Theater.barButton?.takeIf { s != null }?.let { (label, act) -> Pill(label, onClick = act) }
            Pill("Done", on = true) { choosing = false }
        }
        Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Size", Modifier.width(64.dp), style = quiet)
            // A TV's sizes are a dozen: they scroll.
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                s?.sizes?.forEachIndexed { i, n -> Pill(n, on = i == s.size) { s.setSize(i) } }
                    ?: Text(if (s == null) "The film is all round you" else "Set by this place", style = quiet)
            }
            s?.let { Pill(Recline.NAMES[it.recline], on = it.recline > 0) { it.setRecline((it.recline + 1) % Recline.NAMES.size) } }
        }
    }

    /** A word to press: lit when [on], with a chevron when it [opens] a list. */
    @Composable
    private fun Pill(label: String, modifier: Modifier = Modifier, on: Boolean = false, opens: Boolean = false, onClick: () -> Unit) {
        Row(modifier.padding(horizontal = 4.dp).height(Pointed.TARGET_DP.dp)
            .pointed(CircleShape, rest = if (on) 0.24f else 0.10f, label = label) { if (up) onClick(); wake() }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = Palette.textPrimary))
            if (opens) Icon(Symbols.chevronDown, null, Modifier.padding(start = 6.dp).size(16.dp), tint = Palette.textSecondary)
        }
    }

    /** A symbol to press: 60 dp, 64 for Play, 48 for the title row's ([compact]). */
    @Composable
    private fun Key(icon: ImageVector, label: String, big: Boolean = false, compact: Boolean = false, onClick: () -> Unit) {
        val d = if (big) 64.dp else if (compact) Pointed.TARGET_DP.dp else Pointed.PRIMARY_DP.dp
        Box(Modifier.padding(horizontal = 4.dp).size(d)
            .pointed(CircleShape, rest = if (big) 0.16f else 0f, label = label) { if (up) onClick(); wake() }, contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(if (big) 34.dp else if (compact) 24.dp else 28.dp), tint = Palette.textPrimary)
        }
    }

    /** To [seconds] in the film's own time. */
    private fun seek(player: Player?, seconds: Double) {
        Theater.clock?.seek(seconds) ?: player?.seekTo((seconds * 1000).toLong())
    }
}
