package app.lumiere.android.spatial

import android.view.KeyEvent
import com.meta.spatial.runtime.MicrogestureBits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturesTest {
    @Test fun `a thumb tap plays and pauses, and chooses while the player asks something`() {
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), Gestures.keysFor(MicrogestureBits.LeftMicrogestureTapThumb, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER), Gestures.keysFor(MicrogestureBits.RightMicrogestureTapThumb, asking = true))
    }

    @Test fun swipesAreTheArrows() {
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT), Gestures.keysFor(MicrogestureBits.RightMicrogestureSwipeLeft, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT), Gestures.keysFor(MicrogestureBits.LeftMicrogestureSwipeRight, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP), Gestures.keysFor(MicrogestureBits.RightMicrogestureSwipeForward, asking = true))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN), Gestures.keysFor(MicrogestureBits.LeftMicrogestureSwipeBack, asking = true))
    }

    // A thumb tap paused the film as it brought the faded bar up.
    @Test fun `regression - the first tap in a film only brings the bar`() {
        assertFalse(Gestures.delivers(barUp = false, asking = false, carrying = false))
        assertTrue(Gestures.delivers(barUp = true, asking = false, carrying = false))
        assertTrue("a question is answered at once", Gestures.delivers(barUp = false, asking = true, carrying = false))
    }

    // A fist closes the thumb onto the index finger, which the headset reads as a tap.
    @Test fun `regression - a hand carrying the bar neither pauses nor skips the film`() {
        assertFalse(Gestures.delivers(barUp = true, asking = false, carrying = true))
        assertFalse(Gestures.delivers(barUp = true, asking = true, carrying = true))
    }
}
