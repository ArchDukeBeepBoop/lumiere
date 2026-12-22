package app.lumiere.android

import app.lumiere.android.api.Franchise
import app.lumiere.android.api.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FranchiseTest {
    private fun film(id: String, played: Boolean = false) = Item(id = id, name = id, type = "Movie", played = played)
    private fun show(id: String, left: Int?) = Item(id = id, name = id, type = "Series", unplayedCount = left)
    private val order = listOf(film("one", true), show("two", 0), film("three", true), show("four", 5), film("five"))

    @Test fun `next is the title after this one, in the collection's order`() {
        assertEquals("two", Franchise.after(order, "one", unwatched = false)?.id)
        assertNull(Franchise.after(order, "five", unwatched = false))
        assertNull(Franchise.after(order, "not in it", unwatched = false))
    }

    @Test fun `continuing a franchise skips what is already watched`() {
        assertEquals("four", Franchise.after(order, "one", unwatched = true)?.id)
    }

    @Test fun `a show is watched by its unplayed count, not its own flag`() {
        assertTrue(Franchise.watched(show("s", 0)))
        assertFalse(Franchise.watched(show("s", 3)))
        assertFalse(Franchise.watched(Item(id = "s", name = "s", type = "Series", played = true, unplayedCount = 2)))
    }

    @Test fun `an episode stands for its show, once, newest first`() {
        val e1 = Item(id = "e1", name = "e", type = "Episode", seriesId = "show")
        val e2 = Item(id = "e2", name = "e", type = "Episode", seriesId = "show")
        assertEquals(listOf("show", "film"), Franchise.candidates(listOf(e1, e2, film("film"))))
        assertEquals(1, Franchise.candidates(listOf(film("a"), film("b")), limit = 1).size)
    }
}
