package app.lumiere.android.api

import app.lumiere.android.FakeMac
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsTest {
    private val was = Details("Low Tide", "low tide", "1994", "Drama, Sea", "A long story.")

    @Test fun `only what was changed is sent`() {
        assertEquals("{}", was.changesFrom(was).toString())
        assertEquals("""{"Name":"High Tide"}""", was.copy(name = " High Tide ").changesFrom(was).toString())
        assertEquals("""{"ProductionYear":1995}""", was.copy(year = "1995").changesFrom(was).toString())
        assertEquals("""["Drama","Boats"]""", was.copy(genres = "Drama, , Boats").changesFrom(was).getJSONArray("Genres").toString())
    }

    /** regression: a story taken out went as null, which the Mac takes for "leave it alone": it was back the next time. */
    @Test fun `regression - a story that is cleared is gone`() {
        val sent = was.copy(overview = "").changesFrom(was)
        assertTrue(sent.has("Overview"))
        assertEquals("", sent.getString("Overview"))
    }

    /** regression: the name to sort by was sent as SortName, which the Mac doesn't read. */
    @Test fun `regression - the name to sort by is sent as the Mac takes it`() {
        val sent = was.copy(sortName = "tide, low").changesFrom(was)
        assertEquals("tide, low", sent.getString("ForcedSortName"))
        assertTrue(!sent.has("SortName"))
    }

    @Test fun `a year of two digits and a title of none are held back`() {
        assertNull(was.problem(was))
        assertEquals("The year needs four digits.", was.copy(year = "94").problem(was))
        assertEquals("The year needs four digits.", was.copy(year = "").problem(was))
        assertNull("one that never had a year", was.copy(year = "").let { it.problem(it) })
        assertEquals("It needs a title.", was.copy(name = " ").problem(was))
    }

    @Test fun `a title is read as it stands, and saved with what was changed`() = FakeMac { request ->
        if (request.startsWith("GET")) """{"Id":"1","Name":"Low Tide","Type":"Movie","SortName":"low tide","ProductionYear":1994,"Genres":["Drama","Sea"],"Overview":"A long story."}""" else "{}"
    }.use { mac ->
        runBlocking {
            assertEquals(was, mac.server.details("me", "1"))
            mac.server.saveDetails("1", was, was)
            assertTrue("nothing was changed", mac.asked.none { it.startsWith("POST") })
            mac.server.saveDetails("1", was, was.copy(name = "High Tide"))
        }
        val sent = mac.asked.single { it.startsWith("POST") }
        assertTrue(sent.startsWith("POST /Items/1 "))
        assertEquals("High Tide", JSONObject(sent.substringAfter("/Items/1 ")).getString("Name"))
    }

    /** regression: a save the Mac refused closed the page as if it were done. */
    @Test fun `regression - a save that failed is not taken for done`() = FakeMac { null }.use { mac ->
        assertTrue(runBlocking { tryTo { mac.server.saveDetails("1", was, was.copy(name = "High Tide")) } }.isFailure)
    }
}
