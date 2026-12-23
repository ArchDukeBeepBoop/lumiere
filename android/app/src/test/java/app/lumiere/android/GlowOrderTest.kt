package app.lumiere.android

import app.lumiere.android.ui.CardGlass
import app.lumiere.android.ui.GlowOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class GlowOrderTest {
    /** regression: the Quest's glow followed only the spotlight; the Mac's Home follows the card under the pointer. */
    @Test fun `regression - the card pointed at colours the ground ahead of everything`() {
        assertEquals("card", GlowOrder.of("card", "section", "spotlight", "app"))
    }

    @Test fun `a section's page, then the spotlight, then the app's own colour`() {
        assertEquals("section", GlowOrder.of(null, "section", "spotlight", "app"))
        assertEquals("spotlight", GlowOrder.of(null, null, "spotlight", "app"))
        assertEquals("app", GlowOrder.of<String>(null, null, null, "app"))
    }
}

class CardGlassTest {
    private val g = CardGlass

    /** regression: the Quest's poster light was a faint 20 % wash, without the Mac's reflective glass. */
    @Test fun `regression - the glass is brighter than the old wash, and the spot follows the pointer`() {
        org.junit.Assert.assertTrue(g.SPOT > 0.2f)
        assertEquals(Pair(1f, 0f), g.spot(1f, -1f))
        assertEquals(Pair(0.5f, 0.5f), g.spot(0f, 0f))
    }

    @Test fun `the gloss slides against the pointer, as a reflection does`() {
        org.junit.Assert.assertTrue(g.band(1f, 1f) < g.band(0f, 0f))
        org.junit.Assert.assertTrue(g.band(-1f, -1f) > g.band(0f, 0f))
    }

    @Test fun `only the edges the pointer leans toward are lit`() {
        val r = g.rims(1f, 0f)
        assertEquals(0f, r[0]); assertEquals(0f, r[1]); assertEquals(g.RIM, r[2]); assertEquals(0f, r[3])
        assertEquals(listOf(0f, 0f, 0f, 0f), g.rims(0f, 0f))
    }
}
