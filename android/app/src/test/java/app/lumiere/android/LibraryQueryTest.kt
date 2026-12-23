package app.lumiere.android

import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.library
import app.lumiere.android.cache.LibraryCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryQueryTest {
    @Test fun `a letter is a place in the order of names`() {
        val newest = LibraryQuery(LibraryOrder.Added)
        assertEquals(LibraryOrder.Added, newest.sorted)
        assertEquals(LibraryOrder.Title, newest.copy(from = "M").sorted)
    }

    @Test fun `the order and filters are remembered, what was typed is not`() {
        val asked = LibraryQuery(LibraryOrder.Rated, genre = "Drama", unwatched = true, from = "M", named = "tide")
        assertEquals(LibraryQuery(LibraryOrder.Rated, genre = "Drama", unwatched = true), asked.lasting)
        assertTrue(LibraryQuery().plain)
        assertFalse(asked.lasting.plain)
    }

    /** regression: a search in a library left out its genre and its filters. */
    @Test fun `regression - a search keeps the genre and the filters`() = FakeMac { """{"Items":[]}""" }.use { mac ->
        runBlocking { mac.server.library("me", "films", 0, 50, LibraryQuery(genre = "Drama", unwatched = true, starred = true, named = "tide")) }
        val asked = mac.asked.single()
        listOf("SearchTerm=tide", "Genres=Drama", "Filters=IsUnplayed%2CIsFavorite", "ParentId=films").forEach { assertTrue("$it in $asked", asked.contains(it)) }
    }

    @Test fun `the device's copy is asked the same`() {
        val (where, args) = LibraryCache.conditions("films", LibraryQuery(genre = "Drama", unwatched = true, starred = true, from = "M", named = "tide"))
        assertEquals("one value for each ?", where.count { it == '?' }, args.size)
        assertEquals(listOf("films", "%|Drama|%", "m", "%tide%"), args)
        listOf("played = 0", "favorite = 1", "sort_name >= ?").forEach { assertTrue(it, where.contains(it)) }
        assertNull("the copy has no ratings", LibraryCache.column(LibraryOrder.Rated))
        assertTrue(LibraryOrder.entries.filter { it != LibraryOrder.Rated }.all { LibraryCache.column(it) != null })
    }
}
