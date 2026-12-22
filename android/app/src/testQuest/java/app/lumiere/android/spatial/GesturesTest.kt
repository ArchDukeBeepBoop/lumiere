package app.lumiere.android.spatial

import android.view.KeyEvent
import com.meta.spatial.runtime.MicrogestureBits
import org.junit.Assert.assertEquals
import org.junit.Test

class GesturesTest {
    @Test fun aThumbTapIsOkOrPlayPause() {
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER), Gestures.keysFor(MicrogestureBits.RightMicrogestureTapThumb, false))
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), Gestures.keysFor(MicrogestureBits.LeftMicrogestureTapThumb, true))
    }

    @Test fun swipesAreTheArrows() {
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT), Gestures.keysFor(MicrogestureBits.RightMicrogestureSwipeLeft, true))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT), Gestures.keysFor(MicrogestureBits.LeftMicrogestureSwipeRight, true))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP), Gestures.keysFor(MicrogestureBits.RightMicrogestureSwipeForward, false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN), Gestures.keysFor(MicrogestureBits.LeftMicrogestureSwipeBack, false))
    }
}

class GestureDeliveryTest {
    /** regression: a thumb tap paused the film as it brought the faded bar up. */
    @Test fun `regression - in a film the first tap only brings the bar`() {
        org.junit.Assert.assertFalse(Gestures.delivers(inFilm = true, barUp = false))
        org.junit.Assert.assertTrue(Gestures.delivers(inFilm = true, barUp = true))
        org.junit.Assert.assertTrue(Gestures.delivers(inFilm = false, barUp = false))
    }

    /** regression: the room's captions were one fixed size, whatever Subtitles › Size said. */
    @Test fun `regression - the room's captions follow the player's size`() {
        assertEquals(30f, CaptionStyle.size(1))
        org.junit.Assert.assertTrue(CaptionStyle.size(3) > CaptionStyle.size(0))
        assertEquals(CaptionStyle.size(1), CaptionStyle.size(null))
        assertEquals(CaptionStyle.SIZES.last(), CaptionStyle.size(9))
    }
}
