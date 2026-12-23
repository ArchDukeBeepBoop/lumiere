package app.lumiere.android.spatial

import android.view.KeyEvent
import com.meta.spatial.runtime.MicrogestureBits

/**
 * Hands without controllers: a thumb against the side of the index finger as the remote. A tap is play and pause, or
 * chooses while the player asks something. Swipes left and right skip; forward and back are up and down.
 */
object Gestures {
    private val TAP = MicrogestureBits.LeftMicrogestureTapThumb or MicrogestureBits.RightMicrogestureTapThumb
    private val LEFT = MicrogestureBits.LeftMicrogestureSwipeLeft or MicrogestureBits.RightMicrogestureSwipeLeft
    private val RIGHT = MicrogestureBits.LeftMicrogestureSwipeRight or MicrogestureBits.RightMicrogestureSwipeRight
    private val FORWARD = MicrogestureBits.LeftMicrogestureSwipeForward or MicrogestureBits.RightMicrogestureSwipeForward
    private val BACK = MicrogestureBits.LeftMicrogestureSwipeBack or MicrogestureBits.RightMicrogestureSwipeBack

    fun keysFor(gesture: Int, asking: Boolean): List<Int> = buildList {
        if (gesture and TAP != 0) add(if (asking) KeyEvent.KEYCODE_DPAD_CENTER else KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        if (gesture and LEFT != 0) add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (gesture and RIGHT != 0) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (gesture and FORWARD != 0) add(KeyEvent.KEYCODE_DPAD_UP)
        if (gesture and BACK != 0) add(KeyEvent.KEYCODE_DPAD_DOWN)
    }

    /**
     * Whether a gesture reaches the player. While the bar is faded it only brings the bar, so a stray tap doesn't
     * pause the film; from a hand that is [carrying] something it isn't meant at all.
     */
    fun delivers(barUp: Boolean, asking: Boolean, carrying: Boolean): Boolean = !carrying && (barUp || asking)
}
