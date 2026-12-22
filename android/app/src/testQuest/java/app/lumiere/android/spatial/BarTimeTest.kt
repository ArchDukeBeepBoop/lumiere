package app.lumiere.android.spatial

import app.lumiere.android.api.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarTimeTest {
    @Test fun theClockShowsHoursOnlyPastAnHour() {
        assertEquals("42:07", BarTime.clock(2_527_000))
        assertEquals("1:02:05", BarTime.clock(3_725_000))
        assertEquals("0:00", BarTime.clock(-500))
    }

    @Test fun theTimeLeftCountsDownWithATrueMinus() {
        assertEquals("\u221259:00", BarTime.left(60_000, 3_600_000))
        assertEquals("\u22121:02:05", BarTime.left(0, 3_725_000))
        // Past the end it's over, never "−-0:03"; with no length known there's nothing to count down.
        assertEquals("\u22120:00", BarTime.left(3_603_000, 3_600_000))
        assertEquals("", BarTime.left(60_000, 0))
        assertTrue(!BarTime.left(0, 60_000).startsWith("-"))
    }

    @Test fun whatHasArrivedIsMeasuredInTheFilmsOwnTime() {
        assertEquals(0.25f, BarTime.buffered(0, 30_000, 120_000), 1e-4f)
        // Audio the server converts: the stream began a minute in, so its 30 s of buffer reach 1:30.
        assertEquals(0.75f, BarTime.buffered(60_000, 30_000, 120_000), 1e-4f)
        assertEquals(1f, BarTime.buffered(0, 500_000, 120_000), 0f)
        assertEquals(0f, BarTime.buffered(0, 30_000, 0), 0f)
    }

    @Test fun chaptersBreakTheLineWhereTheyBegin() {
        val ticks = BarTime.ticks(listOf(Chapter(0.0, "Opening"), Chapter(600.0, null), Chapter(600.0, null), Chapter(1200.0, null), Chapter(1800.0, "End")), 1_800_000)
        // None at the very start or end, each once, in order.
        assertEquals(2, ticks.size)
        assertEquals(1f / 3, ticks[0], 1e-4f)
        assertEquals(2f / 3, ticks[1], 1e-4f)
        assertTrue(BarTime.ticks(listOf(Chapter(600.0, null)), 0).isEmpty())
    }

    @Test fun aChapterIsNamedOnlyWhenItHasANameOfItsOwn() {
        val chapters = listOf(Chapter(10.0, "The Heist"), Chapter(600.0, "Chapter 2"), Chapter(900.0, " "))
        assertEquals("The Heist", BarTime.chapterAt(chapters, 100_000))
        assertNull(BarTime.chapterAt(chapters, 700_000))
        assertNull(BarTime.chapterAt(chapters, 950_000))
        assertNull(BarTime.chapterAt(chapters, 5_000))
    }

    @Test fun theClocksFiguresAreAllOneWidth() = assertEquals("tnum", BarTime.FIGURES.fontFeatureSettings)

    @Test fun theSpeakerShowsHowLoud() {
        assertEquals(Volume.Mark.OFF, Volume.mark(0f))
        assertEquals(Volume.Mark.LOW, Volume.mark(0.3f))
        assertEquals(Volume.Mark.HIGH, Volume.mark(0.8f))
    }

    @Test fun aPinchOnTheSpeakerSilencesAndAnotherBringsItBack() {
        assertEquals(0f to 0.7f, Volume.toggled(0.7f, 1f))
        assertEquals(0.7f to 0.7f, Volume.toggled(0f, 0.7f))
        // Silenced by the line, not the speaker: there's nothing to go back to, so half way.
        assertEquals(0.5f to 0f, Volume.toggled(0f, 0f))
    }
}

class PauseStillTest {
    @Test fun theStillStandsInsideThePauseCard() {
        // 16:9 at its width, inside the card's height less its inset above and below.
        assertTrue(PauseCard.STILL_DP * 9f / 16f <= PauseCard.HEIGHT_DP - 2 * PauseCard.INSET_V_DP)
        // And leaves the words most of the card.
        assertTrue(PauseCard.STILL_DP < PauseCard.WIDTH_DP / 2)
    }

    @Test fun whatIsPlayingCarriesAStillAndItsChapters() {
        val info = app.lumiere.android.player.Theater.Info("A Film", "2024", null, listOf(Chapter(60.0, "Opening")), "https://example.invalid/still.jpg")
        assertEquals("https://example.invalid/still.jpg", info.still)
        assertEquals(1, info.chapters.size)
        // Made as before, it has neither: the room shows no frame and no breaks.
        val plain = app.lumiere.android.player.Theater.Info("A Film", "2024", null)
        assertNull(plain.still)
        assertTrue(plain.chapters.isEmpty())
    }
}
