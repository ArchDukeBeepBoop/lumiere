package app.lumiere.android.api

import app.lumiere.android.FakeMac
import app.lumiere.android.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSetupTest {
    /** A server that keeps the private list it is sent. */
    private fun keeping(first: String): FakeMac {
        lateinit var mac: FakeMac
        mac = FakeMac { request ->
            if (request.startsWith("GET")) mac.asked.lastOrNull { it.startsWith("POST") }?.substringAfter("/Lumiere/Private ") ?: first else "{}"
        }
        return mac
    }

    /** regression: one library's switch sent this device's own list, and the Mac's private libraries came out on every device. */
    @Test fun `regression - what else is private stays private`() = keeping("""{"Libraries":["a","b"]}""").use { mac ->
        runBlocking {
            assertEquals(setOf("a", "b", "c"), mac.server.setPrivate("c", true))
            assertEquals(setOf("b", "c"), mac.server.setPrivate("a", false))
            assertEquals(setOf("b", "c"), mac.server.privateLibraries())
        }
    }

    /** regression: of two switches pressed one after the other, the first was lost. */
    @Test fun `regression - two libraries made private at once are both private`() = keeping("""{"Libraries":[]}""").use { mac ->
        runBlocking {
            coroutineScope { listOf("a", "b", "c").forEach { launch(Dispatchers.IO) { mac.server.setPrivate(it, true) } } }
            assertEquals(setOf("a", "b", "c"), mac.server.privateLibraries())
        }
    }

    /** regression: Collections stood among the libraries, with Remove Library under it and no folders to add. */
    @Test fun `regression - collections and playlists are not libraries to remove`() = FakeMac {
        """{"Libraries":[{"Id":"f","Name":"Films","CollectionType":"movies","Folders":[{"Id":"1","Path":"/films"}],"ItemCount":3},
            {"Id":"c","Name":"Collections","CollectionType":"boxsets","Folders":[],"ItemCount":0},
            {"Id":"p","Name":"Playlists","CollectionType":"playlists","Folders":[]},{"Id":"o","Name":"Odds","Folders":[]}]}"""
    }.use { mac -> assertEquals(listOf("Films", "Odds"), runBlocking { mac.server.libraries() }.map { it.name }) }

    @Test fun `a list that can't be read is not written over`() = FakeMac { null }.use { mac ->
        assertTrue(runBlocking { tryTo { mac.server.setPrivate("c", true) } }.isFailure)
        assertTrue(mac.asked.none { it.startsWith("POST") })
    }

    @Test fun `a device that keeps its own list leaves the Mac's alone`() {
        val body = Sources.main("Libraries.kt").substringAfter("suspend fun AppState.setPrivate(")
        assertTrue(body.contains("if (settings.privateFollowsMac && mac != null) macPrivate = mac.setPrivate(library, on)"))
        assertTrue(body.contains("else settings.privateLibraries ="))
    }

    /** regression: Remove Library, one press away on a remote, forgot the library and all that was watched in it without asking. */
    @Test fun `regression - a library and a folder are taken away only once asked about`() {
        val page = Sources.main("ui/LibrariesEditor.kt")
        assertEquals(2, Regex("""asking = Removal\(""").findAll(page).count())
        assertTrue("only an answered question removes", page.contains("LButton({ close(); removal.go() }"))
        assertTrue("the remote starts on Cancel", page.contains("LButton(close, Modifier.takesRemote(), primary = false) { Text(\"Cancel\") }"))
    }
}
