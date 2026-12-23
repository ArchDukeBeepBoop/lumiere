package app.lumiere.android.spatial

import android.util.Log
import android.view.KeyEvent
import app.lumiere.android.OpenApp
import app.lumiere.android.player.Theater
import com.meta.spatial.core.Query
import com.meta.spatial.core.SystemBase
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.ControllerType

/**
 * The controllers as the TV's remote during a film. A thumbstick skips left and right, held it repeats, and up or
 * down brings the bar. A or X is play and pause, B or Y goes back, a stick's click opens More. While the player asks
 * a question in its window, the stick moves between the answers and A chooses. Triggers point and grips carry.
 */
class Remote : SystemBase() {
    private var held = 0
    private var heldSince = 0L
    private var lastRepeat = 0L
    private var pinched = 0

    override fun execute() {
        // The SDK's own frame loop: a failure here would stop the app.
        runCatching { read() }.onFailure { Log.w("Lumiere", "remote", it) }
    }

    private fun read() {
        if (OpenApp.press == null) return
        var down = 0
        var pinch = 0
        for (e in Query.where { has(Controller.id) }.eval()) {
            val c = e.getComponent<Controller>()
            if (!c.isActive) continue
            if (isRemote(c.type)) down = down or c.buttonState else pinch = pinch or c.buttonState
        }
        // A pinch anywhere brings the bar, and nothing more.
        if (down != 0 || pinch and pinched.inv() != 0) FilmBar.wake()
        pinched = pinch
        val now = System.currentTimeMillis()
        val fresh = down and held.inv()
        keysFor(fresh, Theater.chromeUp).forEach(::deliver)
        if (fresh != 0) { heldSince = now; lastRepeat = now }
        val directions = down and DIRECTIONS
        if (directions != 0 && fresh and DIRECTIONS == 0 && now - heldSince > REPEAT_AFTER_MS && now - lastRepeat > REPEAT_MS) {
            lastRepeat = now
            keysFor(directions, Theater.chromeUp).forEach(::deliver)
        }
        held = down
    }

    companion object {
        private const val REPEAT_AFTER_MS = 450L
        private const val REPEAT_MS = 140L

        /**
         * Only a controller's buttons are the remote's. A tracked hand is a Controller too, and reports its pinches as
         * A, B, X and Y: read as keys, a pinch closed Where to Watch and a closing fist left the film.
         */
        fun isRemote(type: ControllerType): Boolean = type == ControllerType.CONTROLLER

        /** A key from the controllers or a thumb's gesture, pressed in the player's window. */
        fun deliver(key: Int) {
            if (Theater.active && !Theater.chromeUp && keptByBar(key)) return
            OpenApp.press?.invoke(key)
        }

        /** The keys the bar takes for itself: they would call up the player's hidden window. True when taken. */
        private fun keptByBar(key: Int): Boolean = when (key) {
            KeyEvent.KEYCODE_MENU -> { BarMenu.open("More"); FilmBar.wake(); true }
            KeyEvent.KEYCODE_BACK -> BarMenu.back() || PlacePicker.open.also { if (it) PlacePicker.open = false }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { FilmBar.wake(); true }
            else -> false
        }

        private val UP = ButtonBits.ButtonThumbLU or ButtonBits.ButtonThumbRU
        private val DOWN = ButtonBits.ButtonThumbLD or ButtonBits.ButtonThumbRD
        private val LEFT = ButtonBits.ButtonThumbLL or ButtonBits.ButtonThumbRL
        private val RIGHT = ButtonBits.ButtonThumbLR or ButtonBits.ButtonThumbRR
        private val DIRECTIONS = UP or DOWN or LEFT or RIGHT

        /** The remote's keys for newly pressed [bits]. While the player is [asking], A chooses an answer. */
        fun keysFor(bits: Int, asking: Boolean): List<Int> = buildList {
            if (bits and UP != 0) add(KeyEvent.KEYCODE_DPAD_UP)
            if (bits and DOWN != 0) add(KeyEvent.KEYCODE_DPAD_DOWN)
            if (bits and LEFT != 0) add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (bits and RIGHT != 0) add(KeyEvent.KEYCODE_DPAD_RIGHT)
            if (bits and (ButtonBits.ButtonA or ButtonBits.ButtonX) != 0) add(if (asking) KeyEvent.KEYCODE_DPAD_CENTER else KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            if (bits and (ButtonBits.ButtonB or ButtonBits.ButtonY) != 0) add(KeyEvent.KEYCODE_BACK)
            if (bits and (ButtonBits.ButtonThumbLClick or ButtonBits.ButtonThumbRClick) != 0) add(KeyEvent.KEYCODE_MENU)
        }
    }
}
