package app.lumiere.android.spatial

import android.view.KeyEvent
import app.lumiere.android.Sources
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.toolkit.ControllerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTest {
    @Test fun eitherStickIsTheArrows() {
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT), Remote.keysFor(ButtonBits.ButtonThumbLL, asking = true))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT), Remote.keysFor(ButtonBits.ButtonThumbRR, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP), Remote.keysFor(ButtonBits.ButtonThumbRU, asking = true))
    }

    // During a film A was always play and pause, so a controller could never answer "Resume" or "Still watching?".
    @Test fun `regression - A plays and pauses, and chooses while the player asks something`() {
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), Remote.keysFor(ButtonBits.ButtonX, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER), Remote.keysFor(ButtonBits.ButtonA, asking = true))
    }

    @Test fun bIsBackAndAStickClickIsMenu() {
        assertEquals(listOf(KeyEvent.KEYCODE_BACK), Remote.keysFor(ButtonBits.ButtonY, asking = false))
        assertEquals(listOf(KeyEvent.KEYCODE_MENU), Remote.keysFor(ButtonBits.ButtonThumbRClick, asking = false))
    }

    @Test fun triggersAndGripsAreLeftAlone() =
        assertEquals(emptyList<Int>(), Remote.keysFor(ButtonBits.ButtonTriggerR or ButtonBits.ButtonSqueezeL, asking = false))

    // A tracked hand's pinches are button bits too: one read as B closed Where to Watch, and a closing fist would leave the film.
    @Test fun `regression - a hand's pinches are never the remote's keys`() {
        assertTrue(Remote.isRemote(ControllerType.CONTROLLER))
        assertFalse(Remote.isRemote(ControllerType.HAND))
        val read = Sources.body(Sources.quest("Remote.kt"), "private fun read()")
        assertTrue(read.contains("if (isRemote(c.type)) down = down or c.buttonState else pinch = pinch or c.buttonState"))
        assertFalse("a pinch only brings the bar", Regex("""keysFor\([^)]*pinch""").containsMatchIn(read))
    }
}
