package app.lumiere.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** The room's screen in the picture's shape as shown, not as its pixels count. */
class TheaterShapeTest {
    // The library's 1,187 DVD-sized videos (720 or 704 × 480 or 576) took their pixels' shape on the Quest (2026-11-15).
    @Test fun `regression - a DVD's picture keeps its shape on the room's screen`() {
        // NTSC 16:9 (pixels 32:27) and 4:3 (8:9): 853 and 640 wide over 480.
        assertEquals(853, Theater.shownWidth(720, 32f / 27f))
        assertEquals(640, Theater.shownWidth(720, 8f / 9f))
        // A 1440 × 1080 broadcast with 4:3 pixels is 16:9.
        assertEquals(1920, Theater.shownWidth(1440, 4f / 3f))
    }

    @Test fun squarePixelsAndNonsenseLeaveTheWidthAlone() {
        assertEquals(1920, Theater.shownWidth(1920, 1f))
        assertEquals(720, Theater.shownWidth(720, 0f))
        assertEquals(720, Theater.shownWidth(720, Float.NaN))
        assertEquals(720, Theater.shownWidth(720, Float.POSITIVE_INFINITY))
        assertEquals(0, Theater.shownWidth(0, 1.2f))
    }
}
