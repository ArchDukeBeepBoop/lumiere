package app.lumiere.android.downloads

import app.lumiere.android.FakeMac
import app.lumiere.android.api.Item
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeptPicturesTest {
    @get:Rule val folder = TemporaryFolder()
    private val episode = Item(id = "e1", name = "Pilot", type = "Episode", seriesId = "show", seriesPrimaryTag = "poster", primaryTag = "still")

    /** regression: a saved title had no picture without the Mac, so the downloads were a page of grey boxes just when they were needed. */
    @Test fun `regression - a saved title keeps its pictures`() = runBlocking {
        val files = SideFiles(folder.root)
        val address: (String, String, Int) -> String
        FakeMac { "picture of $it" }.use { mac ->
            files.fetchAll(mac.server, episode)
            val asked = mac.asked.size
            files.fetchAll(mac.server, episode)
            assertEquals("asked for once", asked, mac.asked.size)
            address = { kind, tag, width -> mac.server.imageUrl(if (kind == "Primary" && tag != "still") "show" else "e1", kind, tag, width) }
        }
        // The Mac is gone.
        val http = FakeMac().run { close(); server.http.newBuilder().addInterceptor(files.pictures).build() }
        fun ask(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }
        assertEquals(true, ask(address("Primary", "poster", 300)).startsWith("picture of GET /Items/show/Images/Primary"))
        assertEquals("also larger, and after it was changed there", true, ask(address("Primary", "another", 1200)).startsWith("picture of GET /Items/show/"))
        assertThrows(IOException::class.java) { ask(address("Backdrop", "none", 300)) }
        // Another's are not taken for its own.
        assertThrows(IOException::class.java) { ask(address("Primary", "poster", 300).replace("/show/", "/how/")) }
        assertEquals("one folder holds what goes with the title", true, folder.root.list()!!.all { it.startsWith("e1.") })
    }

    @Test fun `the Mac's own picture is shown while it answers`() = runBlocking {
        val files = SideFiles(folder.root)
        var now = "old"
        FakeMac { now }.use { mac ->
            files.fetchAll(mac.server, episode)
            now = "new"
            val http = mac.server.http.newBuilder().addInterceptor(files.pictures).build()
            fun ask(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }
            assertEquals("the same one is taken from here", "old", ask(mac.server.imageUrl("show", "Primary", "poster", 300)))
            assertEquals("a changed one from the Mac", "new", ask(mac.server.imageUrl("show", "Primary", "changed", 300)))
            assertEquals("and a larger one too", "new", ask(mac.server.imageUrl("show", "Primary", "poster", 1200)))
        }
    }

    @Test fun `only an address of a picture is looked for`() {
        assertEquals("show.Primary.t1", KeptPictures.called("http://mac:8098/Items/show/Images/Primary?tag=t1&maxWidth=300".toHttpUrl()))
        assertNull(KeptPictures.called("http://mac:8098/Items/show/PlaybackInfo".toHttpUrl()))
        assertNull(KeptPictures.called("http://mac:8098/Videos/e1/stream".toHttpUrl()))
        assertEquals("nothing climbs out of the folder", "show.Primary.etcpasswd", KeptPictures.called("http://mac/Items/show/Images/Primary?tag=../../etc/passwd".toHttpUrl()))
    }

    /** regression: a saved episode had no Skip Intro without the Mac. */
    @Test fun `regression - a saved title keeps where its intro is`() = runBlocking {
        val files = SideFiles(folder.root)
        FakeMac { """{"Items":[{"Type":"Intro","StartTicks":100000000,"EndTicks":900000000}]}""" }.use { files.fetchAll(it.server, episode) }
        assertEquals(listOf("Intro" to 10.0), files.marks("e1").map { it.type to it.startSeconds })
        assertEquals(emptyList<String>(), files.marks("e2").map { it.type })
        assertEquals("not read as a download of its own", emptyList<String>(), folder.root.listFiles { f: File -> f.name.endsWith(".json") }!!.map { it.name })
    }
}
