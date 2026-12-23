package app.lumiere.android.spatial

import app.lumiere.android.Sources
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

    // With hands alone nothing left a film but the Meta menu: the window's own Back is out of sight.
    @Test fun `regression - the film's bar offers Back and Home`() {
        val bar = Sources.quest("FilmBar.kt")
        assertTrue(bar.contains("Theater.leave?.let { Key(Symbols.chevronLeft, \"Back\", compact = true, onClick = it) }"))
        assertTrue(bar.contains("Theater.home?.let { Key(Symbols.home, \"Home\", compact = true, onClick = it) }"))
        val theater = Sources.main("player/Theater.kt")
        assertTrue(theater.contains("Theater.leave = film::leave") && theater.contains("OpenApp.homeAsked = SystemClock.elapsedRealtime(); film.leave()"))
        assertTrue("gone with the film", Sources.body(theater, "fun letGo(").contains("leave = null; home = null"))
        assertTrue("the lobby takes Home as it comes back", Sources.main("MainActivity.kt").contains("OpenApp.homeDue(OpenApp.homeAsked"))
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
