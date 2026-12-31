package app.lumiere.android.ui

import app.lumiere.android.FakeMac
import app.lumiere.android.Sources
import app.lumiere.android.api.Item
import app.lumiere.android.api.howMany
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLibraryTest {
    private fun title(new: Boolean) = Item(id = "$new", name = "A", type = "Movie", dateCreated = Instant.now().minusSeconds(if (new) 60 else 30L * 86_400).toString())

    @Test fun `no library stands beside a gap, and none is left out`() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), arranged(6, 2))
        assertEquals(listOf(listOf(0), listOf(1, 2)), arranged(3, 2))
        assertEquals(emptyList<List<Int>>(), arranged(0, 2))
        for (n in 0..12) for (across in 2..4) assertEquals((0 until n).toList(), arranged(n, across).flatten())
    }

    @Test fun `a library says how many it has and how many are new, and nothing it doesn't know`() {
        assertEquals("312 films · 1 new", aboutLibrary("movies", 312, listOf(title(true), title(false))))
        assertEquals("1 show", aboutLibrary("tvshows", 1, listOf(title(false))))
        assertEquals("24+ new", aboutLibrary("music", null, List(24) { title(true) }))
        assertEquals("", aboutLibrary(null, null, emptyList()))
    }

    /** With the Mac out of reach the page was led by empty libraries, and what still plays was under the last of them. */
    @Test fun `regression - with the Mac away what is on the phone leads`() = runBlocking {
        val lists = listOf("Favourites", "Downloaded", "History")
        assertEquals("Downloaded" to listOf("Favourites", "History"), ledBy(lists, away = true, saved = 3) { it == "Downloaded" })
        for ((away, saved) in listOf(true to 0, false to 3)) assertEquals(null to lists, ledBy(lists, away, saved) { it == "Downloaded" })
        // What came before is still shown, and it is known that nothing came since.
        var there = true
        val answer = Answer { if (there) "films" else throw java.io.IOException() }
        for (now in listOf(false, true, false, true)) {
            there = now
            answer.ask()
            assertEquals(!now, answer.missed)
        }
        assertEquals("films", answer.value)
    }

    @Test fun `a library is read out without a comma left over`() {
        assertEquals(listOf("Films", "Films, 312 films"), listOf(readOut("Films", ""), readOut("Films", "312 films")))
        assertEquals("History", readOut("History", null))
    }

    @Test fun `a count that didn't come is not a count of none`() = runBlocking {
        FakeMac { """{"Items":[],"TotalRecordCount":31}""" }.use { mac ->
            assertEquals(31, mac.server.howMany("u", Item(id = "films", name = "Films", type = "CollectionFolder", collectionType = "movies")))
            assertTrue("ParentId=films" in mac.asked.last() && "IncludeItemTypes=Movie&" in mac.asked.last() + "&")
        }
        FakeMac { """{"Items":[]}""" }.use { mac -> assertTrue(runCatching { mac.server.howMany("u", title(false)) }.isFailure) }
    }

    /** Outside the private room a list would otherwise count, and be pictured by, what is in it. */
    @Test fun `every list on the page goes through the room`() {
        val lists = Sources.main("ui/PhoneLibrary.kt").substringAfter("fun keptLists(").substringBefore("\n}")
        for (asked in Regex("""server\.\w+\(""").findAll(lists)) assertTrue(asked.value, Regex("""state\.(enough|visible)\([^)]*\)? ?\{? ?$""").containsMatchIn(lists.substring(0, asked.range.first)))
    }
}
