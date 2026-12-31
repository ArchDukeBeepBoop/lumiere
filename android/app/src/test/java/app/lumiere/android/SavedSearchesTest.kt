package app.lumiere.android

import app.lumiere.android.ui.aboutSaved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedSearchesTest {
    private val store = FakeStore()
    private val searches = SavedSearches(store)

    @Test fun `it keeps the titles in their order, newest search first, and the same words once`() {
        assertTrue(searches.save(" harbour ", listOf("b", "a", "b"), false, 1))
        assertTrue(searches.save("winters", listOf("c"), false, 2))
        assertTrue(searches.save("Harbour", listOf("d"), false, 3))
        assertEquals(listOf(SavedSearch("Harbour", listOf("d"), 3), SavedSearch("winters", listOf("c"), 2)), searches.all(false))
        assertEquals("they are there the next time", searches.all(false), SavedSearches(store).all(false))
        searches.remove("WINTERS", false)
        assertEquals(listOf("Harbour"), searches.all(false).map { it.words })
        assertFalse("nothing to keep", searches.save("  ", listOf("a"), false) || searches.save("empty", emptyList(), false))
    }

    @Test fun `each room has its own, and never the other's`() {
        searches.save("quiet", listOf("p"), inRoom = true)
        searches.save("loud", listOf("o"), inRoom = false)
        assertEquals(listOf("quiet") to listOf("loud"), searches.all(true).map { it.words } to searches.all(false).map { it.words })
        assertEquals(null, searches.named("quiet", inRoom = false))
        searches.remove("quiet", inRoom = false)
        assertEquals(1, searches.all(true).size)
        // Whatever asks for them says which room is open.
        val asking = Sources.kotlin("main").filter { it.name != "SavedSearches.kt" }.flatMap { Regex("""savedSearches\.(all|named|save|remove)\([^\n]*""").findAll(it.readText()).map { m -> m.value } }
        assertTrue("$asking", asking.size >= 4 && asking.all { "state.roomOpen" in it })
    }

    /** Neither the settings the Mac shares out nor the diagnostics read the file they are in. */
    @Test fun `they stay on the device`() {
        assertEquals(listOf("SavedSearches.kt"), Sources.kotlin("main").filter { "getSharedPreferences(\"searches\"" in it.readText() }.map { it.name })
        assertFalse(Prefs.SHARED.any { "search" in it.lowercase() })
    }

    @Test fun `what can't be read is left as it is`() {
        val broken = FakeStore("saved" to "{not a list")
        val searches = SavedSearches(broken)
        assertFalse(searches.save("harbour", listOf("a"), false))
        assertEquals("{not a list", broken.getString("saved", null))
        assertTrue("the other room's is its own", searches.save("harbour", listOf("a"), true))
    }

    @Test fun `someone else signed in finds none`() {
        searches.save("a", listOf("a"), false); searches.save("b", listOf("b"), true)
        searches.forget()
        assertEquals(0, SavedSearches(store).run { all(true) + all(false) }.size)
        assertTrue("ledger.forget(); savedSearches.forget()" in Sources.main("AppState.kt"))
    }

    @Test fun `there are never too many to look through`() {
        repeat(SavedSearches.MOST + 5) { searches.save("words $it", listOf("a"), false) }
        assertEquals(SavedSearches.MOST to "words ${SavedSearches.MOST + 4}", searches.all(false).let { it.size to it.first().words })
    }

    @Test fun `a page says what has gone since, once it knows`() {
        val saved = SavedSearch("harbour", listOf("a", "b", "c"), 0)
        assertTrue(aboutSaved(saved, 2).endsWith(" · 1 no longer here"))
        assertFalse("not while they are still coming", "no longer" in aboutSaved(saved, 0) || "no longer" in aboutSaved(saved, 3))
    }
}
