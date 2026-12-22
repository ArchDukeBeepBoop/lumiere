package app.lumiere.android.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmBarTest {
    @Test fun upForAFewSecondsAfterAWake() {
        assertTrue(FilmBar.shown(playing = true, now = 1_000, until = 4_000, covered = false))
        assertFalse(FilmBar.shown(playing = true, now = 5_000, until = 4_000, covered = false))
    }

    @Test fun alwaysUpWhilePaused() = assertTrue(FilmBar.shown(playing = false, now = 9_000, until = 0, covered = false))

    @Test fun stepsAsideForAMenuOrThePlaces() =
        assertFalse(FilmBar.shown(playing = false, now = 0, until = 9_000, covered = true))

    @Test fun aPinchAlongTheLineIsAShareOfIt() {
        assertEquals(0.25f, Slide.fraction(240f, 960f), 1e-4f)
        // Off either end, and a line not yet laid out, stay inside the film.
        assertEquals(0f, Slide.fraction(-30f, 960f), 0f)
        assertEquals(1f, Slide.fraction(2000f, 960f), 0f)
        assertEquals(0f, Slide.fraction(100f, 0f), 0f)
    }

    @Test fun theTimeShownIsUnderThePinchWhileTheLineIsHeld() {
        assertEquals(1_800_000L, FilmBar.timeAt(scrub = 0.5f, pos = 60_000, dur = 3_600_000))
        assertEquals(60_000L, FilmBar.timeAt(scrub = null, pos = 60_000, dur = 3_600_000))
        // A film whose length isn't known yet keeps its own time.
        assertEquals(60_000L, FilmBar.timeAt(scrub = 0.5f, pos = 60_000, dur = 0))
    }

    // isPlaying is false while a film buffers: the key showed Play, and pressing it called play() on a playing film.
    @Test fun `regression - while the film buffers, Play-Pause pauses it`() {
        assertFalse(FilmBar.offersPlay(playWhenReady = true, state = androidx.media3.common.Player.STATE_BUFFERING, suppressed = false))
        assertFalse(FilmBar.offersPlay(playWhenReady = true, state = androidx.media3.common.Player.STATE_READY, suppressed = false))
        // Paused, stopped or over, it offers Play; and while something else holds the sound, as Media3's own controls do.
        assertTrue(FilmBar.offersPlay(playWhenReady = false, state = androidx.media3.common.Player.STATE_BUFFERING, suppressed = false))
        assertTrue(FilmBar.offersPlay(playWhenReady = true, state = androidx.media3.common.Player.STATE_ENDED, suppressed = false))
        assertTrue(FilmBar.offersPlay(playWhenReady = true, state = androidx.media3.common.Player.STATE_IDLE, suppressed = false))
        assertTrue(FilmBar.offersPlay(playWhenReady = true, state = androidx.media3.common.Player.STATE_READY, suppressed = true))
    }

    @Test fun aControlIsBrighterUnderThePointerAndBigEnoughToAimAt() {
        assertTrue(Pointed.light(0.10f, over = true) > Pointed.light(0.10f, over = false))
        assertEquals(0f, Pointed.light(0f, over = false), 0f)
        assertEquals(1f, Pointed.light(0.95f, over = true), 0f)
        // Horizon OS's minimums (docs/QUEST_PLAN.md §5).
        assertTrue(Pointed.TARGET_DP >= 48 && Pointed.PRIMARY_DP >= 60)
        // The bar is tall enough for a 48 dp row, the line and a 64 dp row.
        assertTrue(FilmBar.WIDTH_DP / FilmBar.ASPECT >= 48 + 28 + 64 + 2 * 12 + 2 * 8)
    }
}
