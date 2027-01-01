package app.lumiere.android.api

import app.lumiere.android.FakeMac
import app.lumiere.android.enoughOf
import app.lumiere.android.forOutside
import app.lumiere.android.genresOf
import app.lumiere.android.ui.whyNotSignedIn
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is asked of the Mac, and what is made of an answer that isn't one. */
class AskingTest {
    private fun film(id: String, library: String? = "films") = Item(id, id, "Movie", libraryId = library)

    /** regression: a page of failures read as "there is nothing here". */
    @Test fun `regression - no answer is an error, never an empty list`() = FakeMac { null }.use { mac ->
        val asks: Map<String, suspend (Server) -> Any?> = mapOf(
            "a show's episodes" to { it.episodes("me", "show", null) }, "its next episode" to { it.nextUp("me", "show") },
            "a library" to { it.library("me", "lib", 0, 50, LibraryQuery()) }, "favourites" to { it.favourites("me", 0, 50) },
            "collections" to { it.collections("me") }, "people" to { it.people("ann") }, "genres" to { it.genres("me", "lib") },
            "what is like it" to { it.similar("me", "film") }, "playlists" to { it.playlists("me") }, "the private libraries" to { it.privateLibraries() },
            "the intro's place" to { it.segments("film") }, "whether it is new" to { it.needsFirstAccount() },
            "what follows a film" to { it.nextInCollection("me", film("1")) },
        )
        val hidden = runBlocking { asks.filter { (_, ask) -> tryTo { ask(mac.server) }.isSuccess }.keys }
        assertEquals(emptySet<String>(), hidden)
    }

    @Test fun `what an older Mac doesn't have is none, not a failure`() = FakeMac { FakeMac.NONE }.use { mac ->
        runBlocking {
            assertNull(ifThere { mac.server.json("Lumiere/Setup") })
            assertFalse(mac.server.needsFirstAccount())
            assertNull(mac.server.nextInCollection("me", film("1")))
        }
    }

    @Test fun `the last of a collection has nothing after it`() = FakeMac { "" }.use { mac ->
        assertNull(runBlocking { mac.server.nextInCollection("me", film("1")) })
    }

    @Test fun `a new Mac says that it needs its first account`() = FakeMac { """{"NeedsAccount":true}""" }.use { mac ->
        assertTrue(runBlocking { mac.server.needsFirstAccount() })
    }

    /** regression: a playlist or collection made in the private room was kept outside it. */
    @Test fun `regression - a new list says whose room it is made in`() = FakeMac { """{"Id":"n"}""" }.use { mac ->
        runBlocking {
            mac.server.newPlaylist("Later", listOf("a"), private = true)
            mac.server.newCollection("Kept", listOf("a"), private = true)
            mac.server.newPlaylist("Later", listOf("a"), private = false)
            mac.server.newCollection("Kept", listOf("a"), private = false)
        }
        assertEquals(listOf(true, true, false, false), mac.asked.map { it.contains("Room=private") })
    }

    /** regression: "New details arrive in a moment" was said of a refresh the Mac had refused. */
    @Test fun `regression - a refused refresh is a failure, in the Mac's words`() =
        FakeMac { FakeMac.refused(409, "this title has no match") }.use { mac ->
            val said = runBlocking { tryTo { mac.server.refreshMetadata("film", true) } }.exceptionOrNull()
            assertEquals("This title has no match.", said?.inWords())
            assertTrue(mac.asked.single().contains("replaceAllMetadata=true"))
        }

    /** regression: a name typed in search was looked for in the private libraries too, and shown. */
    @Test fun `regression - people are asked for by the room's own libraries`() = FakeMac { """{"Items":[]}""" }.use { mac ->
        runBlocking {
            mac.server.people("ann", except = setOf("hidden"))
            mac.server.people("ann", only = setOf("hidden"))
        }
        assertTrue(mac.asked[0].contains("ExcludeLibraryIds=hidden"))
        assertTrue(mac.asked[1].contains("&LibraryIds=hidden") || mac.asked[1].contains("?LibraryIds=hidden"))
    }

    /** regression: the Mac's newest twenty were nearly all private, and Continue Watching showed four of eighty. */
    @Test fun `regression - more is asked for until there is enough for this room`() = runBlocking {
        val all = List(40) { film("$it", if (it % 5 == 0) "films" else "hidden") }
        val asked = mutableListOf<Int>()
        val shown = enoughOf(8, { list -> list.filter { it.libraryId != "hidden" } }) { limit -> asked += limit; all.take(limit) }
        assertEquals(8, shown.size)
        assertEquals("the 1st, 6th, 11th…", listOf("0", "5", "10"), shown.take(3).map { it.id })
        assertEquals(listOf(8, 40), asked)
    }

    @Test fun `it stops once the list is at its end, or the rest doesn't come`() = runBlocking {
        val asked = mutableListOf<Int>()
        assertEquals(3, enoughOf(8, { it }) { limit -> asked += limit; List(3) { film("$it") } }.size)
        assertEquals("a short answer is all there is", listOf(8), asked)
        val some = enoughOf(8, { list -> list.take(2) }) { limit -> if (limit > 8) throw IOException() else List(limit) { film("$it") } }
        assertEquals("some are better than none", 2, some.size)
        assertTrue("no answer at all is a failure", tryTo { enoughOf(8, { it }) { throw IOException() } }.isFailure)
    }

    @Test fun `nothing private, or of a library nobody knows, is named outside the window`() {
        assertEquals(listOf("a"), listOf(film("a"), film("b", "hidden"), film("c", null)).forOutside(setOf("hidden")).map { it.id })
    }

    @Test fun `a genre in two libraries is one card, with both`() {
        assertEquals(listOf("Comedy" to listOf("films"), "drama" to listOf("films", "shows")),
            genresOf(listOf("drama" to "films", "Comedy" to "films", "Drama" to "shows")))
        assertEquals(16, genresOf(List(40) { "Genre $it" to "films" }).size)
    }

    /** regression: a wrong address, a Mac asleep and a wrong password all said the same. */
    @Test fun `regression - what kept you from signing in is said`() {
        assertEquals("The user name or password is wrong.", whyNotSignedIn(ServerError("The user name or password is wrong.", 401), "http://mac:8098"))
        assertEquals("The Mac's answer couldn't be read.", whyNotSignedIn(JSONException("<html>"), "http://mac:8098"))
        assertTrue(whyNotSignedIn(IllegalArgumentException("Invalid URL host"), "http://my mac:8098").startsWith("That isn't an address."))
        assertTrue(whyNotSignedIn(IOException("timeout"), "http://mac:8098").startsWith("Couldn't reach http://mac:8098. Check that"))
    }

    @Test fun `only Home's own answers are kept for the next start`() {
        assertTrue(SnapshotCache.keeps("Shows/NextUp", emptyMap()))
        assertTrue(SnapshotCache.keeps("Items/Latest", mapOf("ParentId" to "films")))
        assertFalse("one show's", SnapshotCache.keeps("Shows/NextUp", mapOf("SeriesId" to "1")))
        assertFalse(SnapshotCache.keeps("Items", emptyMap()))
    }
}
