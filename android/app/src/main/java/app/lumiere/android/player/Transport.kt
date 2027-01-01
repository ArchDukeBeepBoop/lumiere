package app.lumiere.android.player

import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import app.lumiere.android.player.TvRemote.Act
import app.lumiere.android.ui.Symbols

/** One of the round buttons at the bar's right end. */
internal class BarButton(val symbol: ImageVector, val label: String, val action: () -> Unit)

/** A jump just made: which way, and how far or to which chapter. */
internal class Jump(val symbol: ImageVector?, val text: String)

/** The player's controls: whether they show, where the remote or a finger is aiming, and what each key does. */
@Stable
internal class Transport(private val film: Film) {
    private val player = film.player
    private val clock = film.clock

    var visible by mutableStateOf(true)
    /** Counts what the viewer does, each of which puts off the hiding. */
    var touched by mutableIntStateOf(0)
        private set
    var position by mutableFloatStateOf(0f)
        private set
    var duration by mutableFloatStateOf(0f)
        private set
    /** How far has arrived. */
    var ready by mutableFloatStateOf(0f)
        private set
    /** It plays, or will as soon as the file has come: Play/Pause offers Pause. */
    var playing by mutableStateOf(true)
        private set
    /** The picture moves. */
    var moving by mutableStateOf(false)
        private set
    /** Where a scrub is aimed, in seconds, while there is one. */
    var scrubbing by mutableStateOf<Float?>(null)
    /** What the TV's remote is on: -1 the bar, else one of the [buttons]. */
    var zone by mutableIntStateOf(-1)
    var jump by mutableStateOf<Jump?>(null)
    /** The TV's pause screen: paused and left alone. */
    var resting by mutableStateOf(false)

    private var wasPlaying = true
    private var backHeld = false

    /** Something shows at the foot of the picture, which the subtitles step above. */
    val up: Boolean get() = (visible || scrubbing != null) && !film.questioned

    val buttons: List<BarButton> get() = buildList {
        add(BarButton(Symbols.subtitles, "Subtitles") { film.over = Over.Menu("Subtitles") })
        add(BarButton(Symbols.audio, "Audio") { film.over = Over.Menu("Audio") })
        add(BarButton(Symbols.more, "More") { film.over = Over.Menu("More") })
        film.next?.let { add(BarButton(Symbols.next, "Next Episode") { film.open(it.id, 0.0) }) }
    }

    private var lastSubtitles: String? = null

    /** Subtitles off, or on again as they were. */
    fun captions() {
        val all = film.subtitles()
        val on = all.firstOrNull { it.selected }
        if (on != null) lastSubtitles = on.label
        val back = captionsOf(all.map { it.label }, lastSubtitles)
        film.chooseSubtitles(if (on != null) null else all.firstOrNull { it.label == back } ?: return)
    }

    /** Reads the player again. */
    fun read() {
        if (scrubbing == null) position = clock.now().toFloat()
        duration = clock.duration().toFloat()
        ready = position + (player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000f
        playing = !film.loaded || !player.offersPlay
        moving = player.isPlaying
    }

    fun touch() { touched++ }

    fun toggle() = player.toggle()

    /** To [seconds], playing on if it was. */
    fun seek(seconds: Double) {
        scrubbing = null
        clock.seek(seconds)
        read()
    }

    fun skip(seconds: Int) {
        seek(clock.now() + seconds)
        jump = Jump(if (seconds > 0) Symbols.skipForward else Symbols.skipBack, if (seconds > 0) "+$seconds" else "−${-seconds}")
    }

    private fun scrub(forward: Boolean, repeat: Int) {
        if (scrubbing == null) { wasPlaying = !player.offersPlay; player.pause() }
        val step = TvRemote.step(repeat)
        scrubbing = ((scrubbing ?: position) + if (forward) step else -step).coerceIn(0f, duration)
        visible = true
    }

    /** The next chapter's start, or the last one's: its own first when some way into it. */
    private fun chapter(forward: Boolean) {
        val chapters = film.item?.chapters.orEmpty()
        val now = clock.now()
        val to = (if (forward) chapters.firstOrNull { it.startSeconds > now + 1 } else chapters.lastOrNull { it.startSeconds < now - 3 }) ?: return
        seek(to.startSeconds)
        jump = Jump(if (forward) Symbols.next else Symbols.previous, to.name ?: if (forward) "Next chapter" else "Previous chapter")
        visible = true
    }

    /** 1 to 9 for that tenth of the film, 0 for its start. */
    private fun tenth(n: Int) {
        if (duration <= 0) return
        seek(duration * n / 10.0)
        jump = Jump(null, if (n == 0) "Start" else "${n * 10}%")
        visible = true
    }

    /** A key, on a TV's remote or a phone's keyboard. True when it was the player's. */
    fun key(k: KeyEvent): Boolean {
        val down = k.action == KeyEvent.ACTION_DOWN
        if (resting && k.keyCode !in SYSTEM) {
            // Any key wakes the pause screen to the transport, and does nothing else.
            if (!down) { resting = false; visible = true; touch() }
            return true
        }
        if (film.isTv && k.keyCode == KeyEvent.KEYCODE_BACK) return back(k)
        if (!down) return false
        touch()
        if (common(k)) return true
        if (!film.isTv) return onKeyboard(k.keyCode)
        act(TvRemote.down(k.keyCode, k.repeatCount, at()) ?: return false, k.repeatCount)
        return true
    }

    private fun at() = TvRemote.At(visible, zone, scrubbing != null, buttons.size, offered = film.offer != null, refusing = film.refusing, unseen = Theater.enabled)

    private fun act(act: Act, repeat: Int = 0) {
        when (act) {
            Act.Show -> visible = true
            Act.PauseAndShow -> { player.pause(); visible = true }
            Act.Toggle -> toggle()
            Act.ToggleAndShow -> { toggle(); visible = true }
            is Act.Press -> buttons.getOrNull(act.button)?.action?.invoke()
            Act.Commit -> { scrubbing?.let { seek(it.toDouble()) }; player.play() }
            Act.Cancel -> { scrubbing = null; if (wasPlaying) player.play() }
            is Act.Scrub -> scrub(act.forward, repeat)
            is Act.Skip -> { skip(act.seconds); visible = true }
            is Act.Zone -> zone = act.zone
            Act.Take -> film.take()
            Act.TurnDown -> film.turnDown()
            is Act.Choose -> film.refusing = act.no
            Act.Leave -> film.leave()
            Act.Tabs -> film.over = Over.Tabs()
            Act.Menu -> film.over = Over.Menu("More")
            Act.Nothing -> Unit
        }
    }

    /** Back acts on its release, so that holding it always leaves. */
    private fun back(k: KeyEvent): Boolean {
        when {
            k.action == KeyEvent.ACTION_DOWN -> if (k.repeatCount >= 2 && !backHeld) { backHeld = true; film.leave() }
            backHeld -> backHeld = false
            else -> back()
        }
        return true
    }

    /** Back on a TV: one step out of whatever it is in. */
    fun back() {
        touch()
        act(TvRemote.back(at()))
    }

    /** The keys that mean the same on both. */
    private fun common(k: KeyEvent): Boolean {
        when (val code = k.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> chapter(forward = true)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> chapter(forward = false)
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> tenth(code - KeyEvent.KEYCODE_0)
            // The red button.
            KeyEvent.KEYCODE_PROG_RED -> {
                if (film.item?.isEpisode != true) return false
                film.over = if (film.isTv) Over.Tabs("Episodes") else Over.Episodes
            }
            // Held: the chapters, and the pause its press began with taken back.
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (k.repeatCount != 3 || !film.isTv || film.item?.chapters.isNullOrEmpty()) return false
                player.play()
                film.over = Over.Tabs("Chapters")
            }
            else -> return false
        }
        return true
    }

    /** A phone's keyboard or game controller. */
    private fun onKeyboard(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> skip(-10)
            KeyEvent.KEYCODE_DPAD_RIGHT -> skip(10)
            KeyEvent.KEYCODE_MEDIA_REWIND -> skip(-30)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> skip(30)
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { toggle(); visible = true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player.pause()
            KeyEvent.KEYCODE_DPAD_UP -> visible = true
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> film.over = Over.Options
            else -> return false
        }
        return true
    }

    private companion object {
        /** Never the player's, even on the pause screen. */
        val SYSTEM = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER)
    }
}
