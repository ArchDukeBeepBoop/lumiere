package app.lumiere.android.downloads

import app.lumiere.android.FakeMac
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SideFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun subtitle(index: Int, language: String, external: Boolean = true) =
        MediaStream(index, "Subtitle", language, null, "subrip", isDefault = false, isExternal = external)
    private val film = Item(id = "f", name = "Film", type = "Movie", streams = listOf(subtitle(2, "en", external = false), subtitle(3, "en"), subtitle(4, "fr")))
    private fun found(files: SideFiles) = film.streams.map { files.find(film, it)?.readText() }

    /** regression: a saved copy, and so every episode kept ready, played without the subtitles that lie beside its video. */
    @Test fun `regression - a saved copy has the subtitle files beside its video`() = runBlocking {
        FakeMac { "words of ${it.substringAfterLast("Subtitles/")}" }.use { mac ->
            val files = SideFiles(folder.root)
            files.fetch(mac.server, film)
            assertEquals(listOf(null, "words of 3/Stream.srt", "words of 4/Stream.srt"), found(files))
            files.fetch(mac.server, film)
            assertEquals("asked for once", 2, mac.asked.size)
            files.forget(film)
            files.fetch(mac.server, film)
            assertEquals("and again once the Mac has changed them", 4, mac.asked.size)
        }
    }

    @Test fun `one that does not come is asked for the next time`() = runBlocking {
        var there = false
        FakeMac { if (there || "/4/" in it) "words" else null }.use { mac ->
            val files = SideFiles(folder.root)
            files.fetch(mac.server, film)
            assertEquals(listOf(null, null, "words"), found(files))
            there = true
            files.fetch(mac.server, film)
            assertEquals(listOf(null, "words", "words"), found(files))
        }
    }

    /** A file added on the Mac moves the numbers of the others on. */
    @Test fun `a number that has gone to another language is not taken for the old one`() = runBlocking {
        FakeMac { "words" }.use { mac ->
            val files = SideFiles(folder.root)
            files.fetch(mac.server, film)
            assertNull(files.find(film, subtitle(3, "de")))
        }
    }
}
