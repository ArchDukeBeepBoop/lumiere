package app.lumiere.android.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TheaterGeometryTest {
    // A PGS line 600 px wide on a 1920 px film was drawn across 0.8 of the strip: 2.3 times its size, its top cut off.
    @Test fun `regression - a picture subtitle is drawn at its own size, not stretched across the strip`() {
        val line = 600f / 1920f
        assertEquals(line / TheaterGeometry.CAPTIONS_SHARE, CaptionStyle.pictureWidth(line), 1e-4f)
        // As wide as the film, it fills the strip and no more; unknown (Cue.DIMEN_UNSET), the old share.
        assertEquals(1f, CaptionStyle.pictureWidth(1f), 0f)
        assertEquals(0.8f, CaptionStyle.pictureWidth(-Float.MAX_VALUE), 0f)
        // Two lines of it, in the strip's height: the strip is 2.6 lines of 1.8° under the film's foot.
        val spec = TheaterGeometry.sized(5.5f, 1920, 1080, 5.3f)
        val c = TheaterGeometry.captions(spec)
        val picture = c.widthM * CaptionStyle.pictureWidth(0.5f) / (1000f / 150f)
        assertTrue("a two-line PGS ${picture} m in a ${c.heightM} m strip", picture <= c.heightM)
    }

    // The room's captions were one fixed size, whatever Subtitles › Size said.
    @Test fun `regression - the room's captions follow the player's size`() {
        assertEquals(30f, CaptionStyle.size(1))
        assertTrue(CaptionStyle.size(3) > CaptionStyle.size(0))
        assertEquals(CaptionStyle.size(1), CaptionStyle.size(null))
        assertEquals(CaptionStyle.SIZES.last(), CaptionStyle.size(9))
    }

    @Test fun aSizeIsAShareOfYourView() {
        val s = TheaterGeometry.room(1920, 1080)
        // Everyone starts at 45° across: at 3 m about 2.5 m wide, a big TV rather than a wall of picture.
        assertEquals(2.49f, s.widthM, 0.05f)
        assertEquals(5.5f, TheaterGeometry.room(1920, 1080, 4).widthM, 0.1f)
        assertEquals(s.widthM / (16f / 9f), s.heightM, 0.01f)
        assertTrue("larger sizes are wider", TheaterGeometry.room(1920, 1080, 4).widthM > s.widthM)
    }

    @Test fun aScopeFilmIsWideAndLow() {
        val scope = TheaterGeometry.room(1920, 804)
        val flat = TheaterGeometry.room(1920, 1080)
        assertEquals(flat.widthM, scope.widthM, 0.01f)
        assertTrue(scope.heightM < flat.heightM)
    }

    @Test fun aTallPictureNeverOutgrowsYourView() {
        val portrait = TheaterGeometry.room(1080, 1920, 4)
        assertTrue(portrait.heightM <= TheaterGeometry.span(TheaterGeometry.MAX_TALL_DEGREES, 3f) + 1e-3f)
        assertEquals(1080f / 1920f, portrait.widthM / portrait.heightM, 0.01f)
    }

    @Test fun theScreenIsLaidOutAtTheFilmsPixelsUpTo4K() {
        assertEquals(1920, TheaterGeometry.room(1920, 1080).pixelWidth)
        assertEquals(3840, TheaterGeometry.room(7680, 4320).pixelWidth)
    }

    @Test fun captionsSitUnderTheScreensFoot() {
        val s = TheaterGeometry.room(1920, 1080)
        val c = TheaterGeometry.captions(s)
        assertTrue(c.belowMiddleM > s.heightM / 2)
        assertTrue(c.widthM < s.widthM)
    }

    @Test fun nearerSeatsBringTheSameScreenCloser() {
        val mid = TheaterGeometry.room(1920, 1080, 1)
        val near = TheaterGeometry.seated(mid, 0)
        assertEquals(mid.widthM, near.widthM, 1e-4f)
        assertEquals(mid.distanceM * 0.75f, near.distanceM, 1e-4f)
        assertEquals(mid.distanceM, TheaterGeometry.seated(mid, 1).distanceM, 1e-4f)
    }
}
