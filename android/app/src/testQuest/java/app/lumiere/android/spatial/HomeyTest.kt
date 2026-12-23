package app.lumiere.android.spatial

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeyTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test fun `the glow reaches past the screen and dims with the lights up`() {
        val (w, h) = ScreenGlow.size(2f, 1f)
        assertTrue(w > 2f && h > 1f)
        assertTrue(ScreenGlow.strength(lit = true) < ScreenGlow.strength(lit = false))
    }

    @Test fun `a dark film still glows in its own colour`() {
        val c = ScreenGlow.tone(FilmLight.Rgb(0.1f, 0.05f, 0.02f))
        assertEquals(1f, c.red, 1e-2f)
        assertEquals(0.5f, c.green, 1e-2f)
    }

    @Test fun `a paused film's card comes after the house lights' pause, never over a menu`() {
        assertFalse(PauseCard.wanted(paused = true, pausedForMs = 500, covered = false))
        assertTrue(PauseCard.wanted(paused = true, pausedForMs = Lights.RISE_MS, covered = false))
        assertFalse(PauseCard.wanted(paused = true, pausedForMs = 10_000, covered = true))
        assertFalse(PauseCard.wanted(paused = false, pausedForMs = 10_000, covered = false))
    }

    @Test fun `time left and when it ends`() {
        // 20:00 UTC, 42 minutes 10 seconds left: "43 min left", ending at 20:43.
        val now = 20L * 3_600_000
        assertEquals("43 min left · ends at 20:43", PauseCard.left(0, 42 * 60_000 + 10_000, now, twentyFour = true, zone = utc))
        assertEquals("1 hr 30 min left · ends at 21:30", PauseCard.left(30 * 60_000, 120 * 60_000, now, twentyFour = true, zone = utc))
        assertEquals("", PauseCard.left(0, 0, now, twentyFour = true, zone = utc))
    }
}
