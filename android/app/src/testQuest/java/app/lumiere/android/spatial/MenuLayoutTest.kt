package app.lumiere.android.spatial

import app.lumiere.android.player.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuLayoutTest {
    private fun choice(l: String) = Entry.Choice(l, false) {}

    @Test fun `tracks left, how they sound right`() {
        val audio = listOf(choice("Japanese"), choice("English"), Entry.Caption("Sound"), choice("Full Dynamic Range"))
        val (left, right) = MenuLayout.split(audio)
        assertEquals(2, left.size)
        assertEquals(listOf(Entry.Caption("Sound")), right.take(1))
        assertEquals(2, right.size)
    }

    @Test fun `a menu of one half stays one column`() {
        val more = listOf(choice("a"), choice("b"))
        assertEquals(more to emptyList<Entry>(), MenuLayout.split(more))
        // A heading first is the whole menu's, not a second half's.
        assertTrue(MenuLayout.split(listOf(Entry.Caption("Diagnostics"), choice("a"))).second.isEmpty())
    }

    @Test fun `Info leads the sections, as on the Mac`() {
        assertEquals(listOf("Info", "Audio", "Subtitles", "More"), MenuLayout.TABS)
    }
}
