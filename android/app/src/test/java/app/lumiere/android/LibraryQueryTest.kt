package app.lumiere.android

import app.lumiere.android.api.Choice
import app.lumiere.android.api.Facet
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryOrder
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.RunTime
import app.lumiere.android.api.Seen
import app.lumiere.android.api.library
import app.lumiere.android.cache.LibraryCache
import app.lumiere.android.ui.chosen
import app.lumiere.android.ui.lists
import app.lumiere.android.ui.tagsOf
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
        val asked = LibraryQuery(LibraryOrder.Rated, mapOf(Facet.Genre to listOf("Drama")), Seen.Unwatched, from = "M", named = "tide")
        assertEquals(LibraryQuery(LibraryOrder.Rated, mapOf(Facet.Genre to listOf("Drama")), Seen.Unwatched), asked.lasting)
        assertTrue(LibraryQuery().plain)
        assertFalse(asked.lasting.plain)
        assertEquals("the order stays", LibraryQuery(LibraryOrder.Rated, from = "M", named = "tide"), asked.widened())
    }

    private fun asked(q: LibraryQuery, answer: String = """{"Items":[]}"""): String = FakeMac { answer }.use { mac ->
        runBlocking { mac.server.library("me", "films", 0, 50, q) }
        mac.asked.single()
    }

    /** regression: a search in a library left out its genre and its filters. */
    @Test fun `regression - a search keeps the genre and the filters`() {
        val asked = asked(LibraryQuery(facets = mapOf(Facet.Genre to listOf("Drama")), seen = Seen.Unwatched, starred = true, named = "tide"))
        listOf("SearchTerm=tide", "Genres=Drama", "Filters=IsUnplayed%2CIsFavorite", "ParentId=films").forEach { assertTrue("$it in $asked", asked.contains(it)) }
    }

    @Test fun `what the plain list doesn't know is asked of the Mac's own filter, whole`() {
        val asked = asked(LibraryQuery(LibraryOrder.Trending, mapOf(Facet.Year to listOf("1999", "2000"), Facet.Season to listOf("4")), Seen.Started, true, 7, RunTime.Long, true, named = "tide"))
        assertTrue(asked, "/Lumiere/Libraries/films/Titles" in asked)
        listOf("SortBy=Trending", "Years=1999%7C2000", "Quarters=4", "Watch=started", "Favourites=true", "MinRating=7", "Length=long", "Incomplete=true", "Named=tide")
            .forEach { assertTrue("$it in $asked", asked.contains(it)) }
        assertFalse("what isn't chosen isn't sent", "Studios" in asked)
    }

    @Test fun `each thing chosen is let go of alone`() {
        val q = LibraryQuery(facets = mapOf(Facet.Tag to listOf("Sea", "Lamp")), rated = 8)
        assertEquals(3, q.count)
        assertEquals(listOf("Rated 8 and up", "Sea", "Lamp"), q.chosen().map { it.first })
        assertEquals(listOf("Lamp"), q.chosen()[1].second.facets[Facet.Tag])
        assertEquals("the last of a kind leaves nothing behind", LibraryQuery(), LibraryQuery().turned(Facet.Tag, "Sea").turned(Facet.Tag, "Sea"))
    }

    @Test fun `a list is offered only where there is something in it, and keeps what was chosen`() {
        val lists = LibraryQuery(facets = mapOf(Facet.Tag to listOf("Gone"))).lists(mapOf(Facet.Season to listOf(Choice("4", 12))))
        assertEquals(listOf("Sort", "Watched", "Rating", "Length", "Tag", "Season", "Only"), lists.map { it.title })
        assertEquals("Gone", lists.single { it.title == "Tag" }.said)
        val season = lists.single { it.title == "Season" }
        assertEquals("Fall" to 12, season.options.single().run { words to count })
        assertEquals(listOf("4"), season.pick(0).facets[Facet.Season])
        lists.forEach { list -> list.options.indices.forEach { assertTrue(list.title, list.pick(it) != null) } }
    }

    @Test fun `codes are said in words`() {
        assertEquals(listOf("Japanese", "Japan", "Movie", "Airing", "Short episodes", "1999"),
            listOf(Facet.Language.says("ja"), Facet.Country.says("JP"), Facet.Format.says("MOVIE"), Facet.Status.says("airing"), Facet.Format.says("TV_SHORT"), Facet.Year.says("1999")))
    }

    @Test fun `a title's tags follow its genres, none twice`() {
        val item = Item("i", "i", "Movie", genres = listOf("Drama"), tags = listOf("drama", "Lighthouse"))
        assertEquals(listOf(Screen.Genre("Drama"), Screen.Genre("Lighthouse", tag = true)), tagsOf(item))
    }

    @Test fun `the device's copy is asked the same`() {
        val (where, args) = LibraryCache.conditions("films", LibraryQuery(facets = mapOf(Facet.Genre to listOf("Drama")), seen = Seen.Unwatched, starred = true, from = "M", named = "tide"))
        assertEquals("one value for each ?", where.count { it == '?' }, args.size)
        assertEquals(listOf("films", "%|Drama|%", "m", "%tide%"), args)
        listOf("played = 0", "favorite = 1", "sort_name >= ?").forEach { assertTrue(it, where.contains(it)) }
        assertNull("the copy has no ratings", LibraryCache.column(LibraryOrder.Rated))
        assertFalse("nor does it know a year from a tag", LibraryQuery(facets = mapOf(Facet.Year to listOf("1999"))).simple)
        assertFalse(LibraryQuery(facets = mapOf(Facet.Genre to listOf("Drama", "Sea"))).simple)
    }
}
