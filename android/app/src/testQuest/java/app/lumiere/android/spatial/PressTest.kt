package app.lumiere.android.spatial

import app.lumiere.android.Sources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Which presses are clicks: a finger wavers at the glass, and a hand closing on the bar starts with a fingertip on whatever it closes over. */
class PressTest {
    @Before fun fresh() = Press.reset()

    // Its fill stayed where the finger had been, and the film's clock with it, after a press that was no press.
    @Test fun `regression - a press on the line that isn't a click puts the film and the volume back`() {
        val line = Sources.quest("Pointed.kt").substringAfter("internal fun SlideLine(")
        assertTrue("cut short, bounced or carried away", line.contains("if (Press.counts() && letGo) done(f) else cancel(before)"))
        val bar = Sources.quest("FilmBar.kt")
        assertTrue("the film stays where it is", bar.contains("onCancel = { scrub = null }"))
        assertTrue("and so does the volume", Sources.quest("BarTime.kt").contains("onMove = onMove, onCancel = onMove"))
    }

    private fun tap(down: Long, up: Long): Boolean { Press.down(down); Press.up(up); return Press.counts(up) }

    @Test fun `regression - a fingertip wavering at the glass presses once, not twice`() {
        assertTrue(tap(1_000, 1_133))
        // Back on 78 ms after it left: the same press, not a second.
        assertFalse(tap(1_211, 1_422))
    }

    @Test fun `two deliberate taps are two presses`() {
        assertTrue(tap(1_000, 1_150))
        assertTrue(tap(1_150 + Press.BOUNCE_MS + 80, 1_500))
    }

    @Test fun `regression - a press that became a grab is no click`() {
        // A fingertip on a button, then the whole hand closes and carries the bar.
        Press.down(1_000)
        Press.carry(1_100, holding = true)
        Press.up(1_300)
        assertFalse("let go of while carrying", Press.counts(1_300))
        // Still on the button while carrying, lifted well after setting the bar down: still part of the grab.
        Press.down(2_000)
        Press.carry(2_100, holding = true)
        Press.carry(2_500, holding = false)
        Press.up(4_000)
        assertFalse("the carry began during this press", Press.counts(4_000))
    }

    @Test fun `a press just after setting something down was part of letting go, one a moment later counts`() {
        Press.carry(1_000, holding = true)
        Press.carry(2_000, holding = false)
        assertFalse(tap(2_100, 2_250))
        assertTrue(tap(2_000 + Press.AFTER_CARRY_MS + 200, 2_000 + Press.AFTER_CARRY_MS + 350))
    }

    @Test fun `a bounce is judged once, so a key's click after it isn't swallowed`() {
        assertTrue(tap(1_000, 1_100))
        assertFalse(tap(1_150, 1_300))
        // A click from a key, no pointer down first: not held to the bounce before it.
        assertTrue(Press.counts(5_000))
    }

    // Eleven carries on the headset (2026-12-23), a knuckle touching the bar in most of them.
    @Test fun `regression - the hand that carries the bar makes no click sound on it, nor moves its lines`() {
        val pointed = Sources.quest("Pointed.kt")
        assertTrue(pointed.contains("Press.down(now); if (!Press.carrying) Sounds.pressed()"))
        val first = pointed.substringAfter("val down = awaitFirstDown()")
        assertTrue(first.indexOf("if (Press.carrying) return@awaitEachGesture") in 0 until first.indexOf("move(f)"))
    }
}
