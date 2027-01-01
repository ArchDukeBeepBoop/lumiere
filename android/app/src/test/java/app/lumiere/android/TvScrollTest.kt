package app.lumiere.android

import app.lumiere.android.ui.Follow
import app.lumiere.android.ui.TvScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV of 1920 by 1080, and a list of lines 100 high in a panel 800 high. */
class TvScrollTest {
    private fun scroll(down: Follow, offset: Float, size: Float = 100f, shown: Float = 800f) =
        TvScroll(1920f, 1080f, down).calculateScrollDistance(offset, size, shown)

    @Test fun `a list of lines stays still while the next line shows too`() {
        listOf(100f, 300f, 600f).forEach { assertEquals("at $it", 0f, scroll(Follow.Reach, it), 0.01f) }
    }

    /** regression: the line the remote was on stood cut at the panel's edge, as if nothing came after it. */
    @Test fun `regression - the line after the one chosen can be seen, whichever way the remote goes`() {
        assertEquals("the last line showing: its own height more", 100f, scroll(Follow.Reach, 700f), 0.01f)
        assertEquals("below the edge", 200f, scroll(Follow.Reach, 800f), 0.01f)
        assertEquals("the first line showing", -100f, scroll(Follow.Reach, 0f), 0.01f)
        assertEquals("above the edge", -200f, scroll(Follow.Reach, -100f), 0.01f)
    }

    @Test fun `it settles - having scrolled as far as it asked, it asks for no more`() {
        listOf(-250f, -100f, 0f, 60f, 400f, 660f, 700f, 1500f).forEach { from ->
            listOf(100f, 350f, 500f).forEach { size ->
                val by = scroll(Follow.Reach, from, size)
                assertEquals("$size high at $from", 0f, scroll(Follow.Reach, from - by, size), 0.01f)
            }
        }
    }

    @Test fun `something taller than the panel is shown from its top`() {
        assertEquals(-40f, scroll(Follow.Reach, -40f, size = 900f), 0.01f)
        assertEquals(300f, scroll(Follow.Reach, 300f, size = 900f), 0.01f)
    }

    /** regression: the big 1 of a Top 10 went off the screen as the remote came to the first card. */
    @Test fun `regression - a Top 10's first number stays on the screen`() {
        val numbered = TvScroll(1920f, 1080f, Follow.Never, before = 116f)
        assertTrue("where the first card stands", numbered.calculateScrollDistance(227f, 240f, 1920f) <= 1f)
        assertTrue("without it the row moved", scroll(Follow.Never, 227f, 240f, 1920f) > 100f)
        holds("ui/TvHomeRows.kt", "Numbered(row.look == HomeRow.Look.Ranked)")
        holds("music/MusicTop.kt", "        Numbered {")
    }

    @Test fun `a page puts what is chosen on one line, and a row slides under the page's margin`() {
        assertEquals(500f - 108f, scroll(Follow.Line, 500f, shown = 1080f), 0.01f)
        assertEquals(0f, scroll(Follow.Never, 500f, shown = 1080f), 0.01f)
        // A row is as wide as the screen, and slides however the page itself moves.
        listOf(Follow.Line, Follow.Never, Follow.Reach).forEach { assertTrue("$it", scroll(it, 900f, 300f, 1920f) in 780f..800f) }
    }
}
