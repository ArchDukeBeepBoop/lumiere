package app.lumiere.android.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.player.Theater
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols

/**
 * The film's controls in the room, as Apple TV and NEX keep theirs: one slim
 * glass bar (Glass) floating low before you, never the window. Play, ten seconds
 * either way, where you are in the film and what is left (BarTime), Audio and
 * Subtitles, Places, and Screen (Seat, Size, Reset View, your wall) and More.
 * The line is dragged as well as pinched, the time under the pinch shown as it
 * goes, with the chapter there where it has a name of its own; every
 * control lights when pointed at and is 48 dp or more to aim at. It comes up with any button or pinch, stays while
 * you point at it or the film is paused, and fades after a few seconds.
 * Faded it is still there to point at, as NEX's controls come back with a
 * click anywhere: the first pinch only brings it up, so a stray one never
 * pauses the film. Menus open just above it (BarMenu), never the window,
 * and the bar steps aside for Where to Watch and for the player's questions.
 */
object FilmBar {
    /** Panel width in the room; the panel is [ASPECT] times wider than tall. */
    const val WIDTH_M = 0.62f
    /** Tall enough for 48 dp words and 60 dp keys (it was 5.2, with 38 dp words). */
    const val ASPECT = 4.8f
    const val WIDTH_DP = 960f
    private const val SHOWS_MS = 4000L

    private var until by mutableLongStateOf(0L)
    /** The bar's title line: the film or episode, set by the stage. */
    var title by mutableStateOf("")

    /** Up for a few seconds more: a button, a pinch, the pointer over it. */
    fun wake() { until = System.currentTimeMillis() + SHOWS_MS }

    /** Whether it shows now: paused, or woken lately, with nothing else open over the film. */
    fun shown(playing: Boolean, now: Long, until: Long, covered: Boolean): Boolean = !covered && (!playing || now < until)

    private var up by mutableStateOf(true)
    /** The bar is showing now (not faded). */
    val isUp: Boolean get() = up

    /**
     * Seat and Screen Size, as Apple's player keeps its seat picker beside
     * the film: [seats] null where the place fixes your seat (its own drawn
     * screen), [sizes] null where it fixes the screen. Set by the stage.
     */
    class Screen(val seats: List<String>?, val seat: Int, val sizes: List<String>?, val size: Int,
                 val setSeat: (Int) -> Unit, val setSize: (Int) -> Unit,
                 val recline: Int = 0, val setRecline: (Int) -> Unit = {})
    var screen by mutableStateOf<Screen?>(null)
    /** Brings the screen and bar back before you; set by the stage. */
    var resetView: () -> Unit = {}

    /** The bar shows Seat and Size instead of the transport, until Done. */
    private var choosing by mutableStateOf(false)

    /**
     * Whether Play/Pause offers Play: the film not asked to play, stopped, over, or its sound held by
     * something else — as Media3's own controls decide (Util.shouldShowPlayButton). Never by isPlaying,
     * which is false while the film only buffers: the key showed Play then, and pressing it couldn't pause.
     */
    fun offersPlay(playWhenReady: Boolean, state: Int, suppressed: Boolean): Boolean =
        !playWhenReady || state == androidx.media3.common.Player.STATE_IDLE || state == androidx.media3.common.Player.STATE_ENDED || suppressed

    private fun offersPlay(p: androidx.media3.common.Player): Boolean =
        offersPlay(p.playWhenReady, p.playbackState, p.playbackSuppressionReason != androidx.media3.common.Player.PLAYBACK_SUPPRESSION_REASON_NONE)

    /** The time shown beside the title: where a drag along the line would land, while one is held. */
    fun timeAt(scrub: Float?, pos: Long, dur: Long): Long = if (scrub == null || dur <= 0) pos else (scrub * dur).toLong()

    @Composable
    fun Panel() {
        val player = Theater.player
        var pos by remember { mutableLongStateOf(0L) }
        var dur by remember { mutableLongStateOf(0L) }
        var playing by remember { mutableStateOf(true) }
        // The picture moving, which it isn't while the film buffers: the bar stays up then, saying so.
        var moving by remember { mutableStateOf(true) }
        var vol by remember { mutableFloatStateOf(1f) }
        // The level a pinch on the speaker brings back.
        var before by remember { mutableFloatStateOf(1f) }
        // How much of the film has arrived, as a share of it.
        var buffered by remember { mutableFloatStateOf(0f) }
        // A pinch held on the line: where it is, until it lets go and the film goes there.
        var scrub by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(player) {
            while (true) {
                // The film's own time (Clock), right for audio the server converts as well.
                val c = Theater.clock
                player?.let { pos = c?.let { k -> (k.now() * 1000).toLong() } ?: it.currentPosition
                    dur = c?.let { k -> (k.duration() * 1000).toLong() } ?: it.duration.coerceAtLeast(0L)
                    playing = !offersPlay(it); moving = it.isPlaying; vol = it.volume
                    buffered = BarTime.buffered(((c?.offset ?: 0.0) * 1000).toLong(), it.bufferedPosition, dur) }
                // An offer (Skip Intro, Next Episode) keeps the bar up while it stands.
                if (BarMenu.kind != null || Theater.offer != null) wake()
                up = shown(moving, System.currentTimeMillis(), until, Theater.chromeUp || PlacePicker.open)
                kotlinx.coroutines.delay(250)
            }
        }
        val alpha by androidx.compose.animation.core.animateFloatAsState(if (up) 1f else 0f, label = "bar")
        val chapters = Theater.info?.chapters.orEmpty()
        val ticks = remember(chapters, dur) { BarTime.ticks(chapters, dur) }
        Column(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }.glass(Glass.BAR_DP)
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(); wake() } } }
                .padding(horizontal = 28.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val s = screen
            if (choosing) { Choosing(s); return@Column }
            Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
                    // While the line is held, the chapter under the pinch, where it has a name of its own.
                    val chapter = scrub?.let { BarTime.chapterAt(chapters, timeAt(it, pos, dur)) }
                    if (chapter != null) Text("  ·  $chapter", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.textSecondary))
                }
                // Asked to play but not moving: the film is loading (the window's own spinner is out of sight).
                if (playing && !moving) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = Palette.accent, strokeWidth = 2.dp)
                    Text("Loading", Modifier.padding(start = 10.dp, end = 20.dp), style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
                }
                // Volume at the top right, as Apple's player keeps it: the film's own, under the headset's.
                VolumeControl(vol, live = { up }, onMiss = ::wake,
                    onToggle = { if (up) { val (v, b) = Volume.toggled(vol, before); vol = v; before = b; player?.volume = v }; wake() },
                    onMove = { f -> vol = f; player?.volume = f; wake() })
            }
            // Where you are: pinch anywhere along it, or hold and drag; the film goes there when you let go.
            ScrubRow(pos, dur, scrub, buffered, ticks, live = { up && dur > 0 }, onMiss = ::wake,
                onMove = { f -> scrub = f; wake() },
                onDone = { f -> scrub = null; pos = (f * dur).toLong(); seek(player, f * dur / 1000.0); wake() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Key(Symbols.info, "Info") { BarMenu.open("Info") }
                Key(Symbols.audio, "Audio") { BarMenu.open("Audio") }
                Key(Symbols.subtitles, "Subtitles") { BarMenu.open("Subtitles") }
                Spacer(Modifier.weight(1f))
                Key(Symbols.skipBack, "Back 10 Seconds") { seek(player, (pos - 10_000).coerceAtLeast(0) / 1000.0) }
                Key(if (playing) Symbols.pause else Symbols.play, if (playing) "Pause" else "Play", big = true) {
                    player?.let { if (offersPlay(it)) it.play() else it.pause() }
                }
                Key(Symbols.skipForward, "Forward 10 Seconds") { seek(player, (pos + 10_000) / 1000.0) }
                Spacer(Modifier.weight(1f))
                // Skip Intro or Next Episode, lit, where the eye already is.
                Theater.offer?.let { (label, act) -> Pill(label, on = true, onClick = act) }
                // The place, by name, one pinch from changing (Where to Watch).
                Pill(PlacePicker.current().label, Modifier.widthIn(max = 200.dp), opens = true) { PlacePicker.open = true }
                // Seat, Size, Reset View and your wall: everything about the screen behind one word.
                Pill("Screen") { choosing = true }
                Key(Symbols.more, "More") { BarMenu.open("More") }
            }
        }
    }

    /**
     * The screen's own controls in place of the transport, until Done: Seat and
     * Size where the place leaves them to you, Reset View, and your wall (TV Mode).
     */
    @Composable
    private fun Choosing(s: Screen?) {
        Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Seat", Modifier.width(64.dp), style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
            s?.seats?.forEachIndexed { i, n -> Pill(n, on = i == s.seat) { s.setSeat(i) } }
                ?: Text(if (s == null) "The film is all round you" else "This place's own", style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
            Spacer(Modifier.weight(1f))
            Pill("Reset View") { resetView() }
            Theater.barButton?.takeIf { s != null }?.let { (label, act) -> Pill(label, onClick = act) }
            Pill("Done", on = true) { choosing = false }
        }
        Row(Modifier.height(Pointed.TARGET_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Size", Modifier.width(64.dp), style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
            // A TV's sizes are a dozen: they scroll rather than squeeze.
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                s?.sizes?.forEachIndexed { i, n -> Pill(n, on = i == s.size) { s.setSize(i) } }
                    ?: Text(if (s == null) "The film is all round you" else "This place's own screen", style = TextStyle(fontSize = 15.sp, color = Palette.textSecondary))
            }
            // Leaning back (Recline): one press for the next, Upright after Reclined.
            s?.let { Pill(Recline.NAMES[it.recline], on = it.recline > 0) { it.setRecline((it.recline + 1) % Recline.NAMES.size) } }
        }
    }

    /**
     * A word to press, 48 dp tall to aim at: lit when [on], brighter when pointed at; a first pinch on the
     * faded bar only wakes it. One that [opens] a list says so with a chevron after its word.
     */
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

    @Composable
    private fun Key(icon: ImageVector, label: String, big: Boolean = false, onClick: () -> Unit) {
        val d = if (big) 64.dp else Pointed.PRIMARY_DP.dp
        Box(Modifier.padding(horizontal = 4.dp).size(d)
            .pointed(CircleShape, rest = if (big) 0.16f else 0f, label = label) { if (up) onClick(); wake() }, contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(if (big) 34.dp else 28.dp), tint = Palette.textPrimary)
        }
    }

    /** To [seconds] in the film's own time, through its Clock where there is one. */
    private fun seek(player: androidx.media3.common.Player?, seconds: Double) {
        Theater.clock?.seek(seconds) ?: player?.seekTo((seconds * 1000).toLong())
    }

}
