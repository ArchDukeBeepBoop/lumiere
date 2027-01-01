package app.lumiere.android

import app.lumiere.android.ui.HomeCard
import app.lumiere.android.ui.HomeRow
import app.lumiere.android.ui.OnHome
import app.lumiere.android.ui.Pages
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A long list read ten at a time. */
class PagesTest {
    private val asked = mutableListOf<Pair<Int, Int>>()
    private var titles = (1..25).map { "t$it" }
    private var down = false
    private var saved = emptyList<String>()

    private fun pages(keep: (String) -> Boolean = { true }) = Pages(10, { it: String -> it }, { start, count -> saved.drop(start).take(count) }, keep) { start, count ->
        asked += start to count
        if (down) throw IOException("away")
        titles.drop(start).take(count)
    }

    @Test fun `it reads on to the end, and then asks no more`() = runBlocking {
        val pages = pages()
        repeat(5) { pages.more() }
        assertEquals(titles, pages.rows)
        assertTrue(pages.ended)
        assertEquals(listOf(0 to 10, 10 to 10, 20 to 10), asked)
    }

    @Test fun `regression - a page that didn't come is not the end of the list`() = runBlocking {
        val pages = pages()
        pages.more()
        down = true
        pages.more()
        assertNotNull(pages.problem)
        assertFalse(pages.ended)
        assertEquals("what is there stays", 10, pages.rows.size)
        assertFalse("it isn't asked again by itself", pages.wants(9))
        down = false
        pages.again()
        assertTrue(pages.wants(9))
        pages.more()
        assertEquals(20, pages.rows.size)
    }

    @Test fun `this device's own copy stands in for the Mac`() = runBlocking {
        saved = titles
        down = true
        val pages = pages()
        pages.more()
        assertEquals(titles.take(10), pages.rows)
        assertNull(pages.problem)
    }

    @Test fun `one that comes twice is shown once, and one kept back not at all`() = runBlocking {
        titles = (1..10).map { "t$it" } + listOf("t10", "secret", "t11")
        val pages = pages { it != "secret" }
        repeat(2) { pages.more() }
        assertEquals((1..11).map { "t$it" }, pages.rows)
        assertEquals("the next is asked for after all that came", 13, pages.asked)
    }

    /** Coming back to a library read to its end asked for all of it again. */
    @Test fun `regression - a page come back to asks only for what is round the one shown`() = runBlocking {
        titles = (1..200).map { "t$it" }
        val pages = pages()
        repeat(12) { pages.more() }
        asked.clear()
        titles = titles.map { if (it == "t65") "t65" else it }
        pages.refresh(at = 64)
        assertEquals(listOf(50 to 30), asked)
        assertEquals(titles.take(120), pages.rows)
        down = true
        pages.refresh(at = 64)
        assertEquals("no answer changes nothing", titles.take(120), pages.rows)
        assertNull(pages.problem)
    }

    /** With the foot alone on the page, a grid took it for its place and followed it down past the first thirty titles. */
    @Test fun `regression - a list that fills in opens at its top`() {
        val places = Sources.kotlin("main").flatMap { file -> file.readLines().filter { Regex("""(item|line)\b.*\bFoot\(""").containsMatchIn(it) } }
        assertTrue("$places", places.size >= 6)
        places.forEach { assertFalse(it.trim(), it.contains("key = ") || Regex("""(item|line)\("""").containsMatchIn(it)) }
    }

    /** After one letter both search pages were bare: it is too little to search by, and nothing said so. */
    @Test fun `regression - what was searched for before stays until there is enough to go by`() {
        for (page in listOf("tv/TvSearch.kt", "ui/SearchScreen.kt")) {
            assertTrue(page, Sources.main(page).contains("if (finder.idle)"))
            assertFalse(page, Sources.main(page).contains("term.isBlank()"))
        }
        assertTrue(Sources.main("ui/Finder.kt").contains("if (idle) { titles = emptyList()"))
    }

    /** regression: going down Home, the remote came to the second card of a row whose cards are narrower than those above. */
    @Test fun `regression - Home's rows are come into at the first card, or the one that was left`() {
        val rows = Sources.main("ui/TvHomeRows.kt")
        assertTrue(rows.contains(".entered(first)") && rows.contains("if (i == comesTo) Modifier.wayIn(first)"))
        assertTrue(Sources.main("music/AlbumScreen.kt").contains("LazyRow(Modifier.entered(first)"))
        fun row(key: String, cards: Int) = HomeRow(key, key, HomeRow.Look.Poster, (1..cards).map { HomeCard("$key$it", "$it", null) { Screen.Home } })
        val at = OnHome()
        val films = row("films", 8)
        assertEquals(0, at.wayInto(films))
        at.on(films, 5)
        assertEquals("another row still begins at its first", 0, at.wayInto(row("shows", 8)))
        assertEquals(5, at.wayInto(films))
        assertEquals("fewer since", 2, at.wayInto(row("films", 3)))
    }

    @Test fun `regression - the remote comes into a row at its first card`() {
        val row = Sources.main("tv/TitleRows.kt")
        assertTrue(row.contains("LazyRow(Modifier.entered(first)") && row.contains("if (i == 0) Modifier.wayIn(first)"))
        for (page in listOf("tv/TvPerson.kt", "tv/TvSearch.kt", "tv/TvLibraryGrid.kt", "tv/TvDetail.kt")) assertTrue(page, Sources.main(page).contains("TitleRow("))
        // One off the screen can't be asked for the remote: it would stop the app.
        assertTrue(Sources.main("ui/Steer.kt").contains("first != null && first.shown > 0 -> first.at"))
    }
}
