package app.lumiere.android

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import app.lumiere.android.api.shuffleFrom
import app.lumiere.android.music.Music
import app.lumiere.android.tv.SongBar
import app.lumiere.android.ui.FocusDirection
import app.lumiere.android.ui.Idle
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.OnPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a TV remote's keys do beyond moving, outside a film: Back held or pressed twice, Menu, and Play/Pause on a card. */
internal class RemoteKeys(private val state: AppState, private val tick: () -> Unit) {
    private var swallowOkUp = false
    private var lastBack = 0L
    private var backHeld = false
    private var menuHeld = false
    private var playHeld = false
    private var musicClosed = false
    private var lastPlay = 0L
    private var pendingPlay: Job? = null

    /** True when the key has done its work here. */
    fun take(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (endsScreensaver(event, down) || backTwice(event)) return true
        if (down && event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (state.settings.focusSound) tick()
            FocusDirection.dx = when (event.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1f; KeyEvent.KEYCODE_DPAD_RIGHT -> 1f; else -> 0f }
            FocusDirection.dy = when (event.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> -1f; KeyEvent.KEYCODE_DPAD_DOWN -> 1f; else -> 0f }
        }
        if (state.session == null || state.top is Screen.Player) return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_BACK -> back(event, down)
            KeyEvent.KEYCODE_MENU -> menu(event, down)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> closesMusic(event, down) || play(event, down)
            KeyEvent.KEYCODE_MEDIA_STOP -> (Music.current != null).also { if (it && down) closeMusic() }
            else -> false
        }
    }

    /** Any key ends the screensaver without also doing what it says; OK opens what is showing. */
    private fun endsScreensaver(event: KeyEvent, down: Boolean): Boolean {
        val minutes = state.settings.screensaverMinutes
        val saving = Flavor.tv && minutes > 0 && state.top !is Screen.Player && System.currentTimeMillis() - Idle.last >= minutes * 60_000L
        val shown = Idle.showing
        Idle.poke()
        if (saving) {
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
            if (ok && down && shown != null) state.push(if (Idle.resumes) Screen.Player(shown.id, null) else Screen.Detail(shown.id))
            if (ok) swallowOkUp = true
            return true
        }
        if (swallowOkUp && !down) { swallowOkUp = false; return true }
        return false
    }

    /** Two quick presses of Back: Home, from however deep. */
    private fun backTwice(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK || event.action != KeyEvent.ACTION_UP || event.repeatCount != 0 ||
            state.top is Screen.Player || state.stack.size <= 2) return false
        val again = event.eventTime - lastBack < 400
        lastBack = if (again) 0 else event.eventTime
        if (again) state.tab(Screen.Home)
        return again
    }

    /** Back held: Home, from anywhere. Its release is not also a Back. */
    private fun back(event: KeyEvent, down: Boolean): Boolean {
        if (down && event.repeatCount == 3) {
            state.confirmExit = false; state.tab(Screen.Home)
            backHeld = true
        }
        if (event.repeatCount > 0) return true
        return (!down && backHeld).also { if (it) backHeld = false }
    }

    /** Menu takes back a change just made while its notice shows; held on Home, the quick toggles. */
    private fun menu(event: KeyEvent, down: Boolean): Boolean {
        if (Notice.current?.undo != null) {
            if (!down) Notice.takeBack()
            return true
        }
        if (state.top != Screen.Home) return false
        if (down && event.repeatCount == 3) { state.quickToggles = true; menuHeld = true }
        if (event.repeatCount > 0) return true
        return (!down && menuHeld).also { if (it) menuHeld = false }
    }

    /** Play/Pause held while music is on closes the player, from any page. Its release is not also a press. */
    private fun closesMusic(event: KeyEvent, down: Boolean): Boolean {
        if (down && event.repeatCount == 3 && Music.current != null) { closeMusic(); musicClosed = true }
        if (!musicClosed) return false
        if (!down) musicClosed = false
        return true
    }

    private fun closeMusic() {
        if (SongBar.on) OnPage.back()
        Music.stop()
        if (state.top == Screen.NowPlaying) state.pop()
        Notice.show("Music closed")
    }

    /**
     * Play/Pause on a card plays it (a show, its next episode). Held, it shuffles; pressed twice quickly on Home, it
     * plays the first title in Up Next, wherever the remote is.
     */
    private fun play(event: KeyEvent, down: Boolean): Boolean {
        // Music that is heard is what the button pauses, on whatever card the remote is. On the song's own bar it plays it, too.
        if ((Music.isPlaying || SongBar.on) && event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (!down) Music.toggle()
            return true
        }
        val target = state.focusedItem ?: return false
        if (state.top == Screen.NowPlaying) return false
        if (down) {
            if (event.repeatCount == 3) {
                playHeld = true
                state.act {
                    val userId = state.session?.userId ?: return@act
                    state.server?.shuffleFrom(userId, target)?.let { state.push(Screen.Player(it.id, 0.0)) }
                }
            }
            return true
        }
        val top = state.upNextTop?.takeIf { state.top == Screen.Home }
        when {
            playHeld -> playHeld = false
            top == null -> state.push(Screen.Player(target.id, null))
            event.eventTime - lastPlay < 450 -> { pendingPlay?.cancel(); lastPlay = 0; state.push(Screen.Player(top.id, null)) }
            else -> {
                lastPlay = event.eventTime
                pendingPlay = state.scope.launch { delay(450); state.push(Screen.Player(target.id, null)) }
            }
        }
        return true
    }
}

/** A key from the phone, as if pressed on the TV's own remote. */
internal fun pressRemoteKey(activity: Activity, state: AppState, key: String) {
    fun volume(direction: Int) = (activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        .adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    val code = when (key) {
        "home" -> { state.tab(Screen.Home); return }
        "volup" -> { volume(AudioManager.ADJUST_RAISE); return }
        "voldown" -> { volume(AudioManager.ADJUST_LOWER); return }
        "mute" -> { volume(AudioManager.ADJUST_TOGGLE_MUTE); return }
        "up" -> KeyEvent.KEYCODE_DPAD_UP
        "down" -> KeyEvent.KEYCODE_DPAD_DOWN
        "left" -> KeyEvent.KEYCODE_DPAD_LEFT
        "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
        "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
        "back" -> KeyEvent.KEYCODE_BACK
        "menu" -> KeyEvent.KEYCODE_MENU
        "playpause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        else -> return
    }
    val now = SystemClock.uptimeMillis()
    activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
    activity.dispatchKeyEvent(KeyEvent(now, now + 40, KeyEvent.ACTION_UP, code, 0))
}
