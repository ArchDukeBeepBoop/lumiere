package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.ui.Place
import app.lumiere.android.ui.placeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Back finds: the page as it was left, with the remote where it had been. */
class PlaceTest {
    private fun library(id: String, name: String = "Films", tag: String? = null) = Screen.Library(Item(id = id, name = name, type = "CollectionFolder", primaryTag = tag))

    @Test fun `the card the remote was on takes it back, once`() {
        val place = Place().apply { comeBack() }
        assertFalse("a page seen for the first time has nowhere to go back to", place.returning)
        place.onCard = 7
        place.comeBack()
        assertTrue(place.returning)
        assertFalse(place.takesBack(3))
        assertTrue(place.takesBack(7))
        assertFalse(place.takesBack(7))
    }

    @Test fun `a card that has gone since takes nothing back later`() {
        val place = Place().apply { onCard = 7; comeBack(); settled() }
        assertFalse(place.returning)
        assertFalse(place.takesBack(7))
    }

    @Test fun `what a page had loaded is still there`() {
        val place = Place()
        val rows = place.get("rows") { mutableListOf("a") }
        assertSame(rows, place.get("rows") { mutableListOf("another") })
        assertEquals(listOf("b"), place.get("titles") { listOf("b") })
    }

    @Test fun `each page open has a place of its own`() {
        assertEquals("a library's new picture doesn't make it another page", placeOf(library("a"), 2, false), placeOf(library("a", tag = "new"), 2, false))
        assertNotEquals(placeOf(library("a"), 2, false), placeOf(library("b"), 2, false))
        assertNotEquals("the same title over itself", placeOf(Screen.Detail("t"), 2, false), placeOf(Screen.Detail("t"), 3, false))
        assertNotEquals("the room's Home is not the other", placeOf(Screen.Home, 1, false), placeOf(Screen.Home, 1, true))
        assertNotEquals("two showings of one film", placeOf(Screen.Player("f", null), 2, false), placeOf(Screen.Player("f", null), 2, false))
    }
}
