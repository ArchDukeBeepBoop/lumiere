package app.lumiere.android.downloads

import app.lumiere.android.api.Item
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsTest {
    private val episode = Item(id = "e", name = "Pilot", type = "Episode", seriesName = "The Show")

    /** regression: a title saved from the private room was named in the system's notification. */
    @Test fun `regression - the notification never names a private title`() {
        assertEquals("Lumiere", Downloads.notificationTitle(episode, private = true))
        assertEquals("The Show · Pilot", Downloads.notificationTitle(episode, private = false))
    }

    /** regression: a download cut off half-way counted as whole once the system had forgotten it, and played to a dead stop. */
    @Test fun `regression - a file cut short is not whole`() {
        assertFalse(Downloads.isWhole(length = 500, size = 1_000))
        assertFalse(Downloads.isWhole(length = 0, size = 0))
        assertTrue(Downloads.isWhole(length = 1_000, size = 1_000))
        assertTrue("saved before sizes were noted", Downloads.isWhole(length = 1_000, size = 0))
    }

    /** regression: the TV's list stood in whatever order the disk gave it, a show's episodes all mixed. */
    @Test fun `regression - downloads stand by name, and a show's episodes in their order`() {
        fun saved(name: String, show: String? = null, season: Int? = null, number: Int? = null) = Download(name, 0, File(name),
            Item(id = name, name = name, type = if (show == null) "Movie" else "Episode", seriesName = show, parentIndexNumber = season, indexNumber = number))
        val found = listOf(saved("Nine", "Harbour", 2, 1), saved("Winter 10"), saved("Two", "Harbour", 1, 2), saved("winter 9"), saved("One", "Harbour", 1, 1))
        assertEquals(listOf("One", "Two", "Nine", "winter 9", "Winter 10"), found.sortedWith(shelfOrder).map { it.id })
    }

    /** regression: the episodes kept ready stayed for good, so a device filled up with ones already watched. */
    @Test fun `regression - an episode kept ready has had its turn once it is watched`() {
        fun kept(played: Boolean, times: Int) = Download("e", 0, File("e"), episode.copy(played = played, playCount = times), kept = true)
        assertFalse("still to be watched", kept(false, 0).watchedSince(episode))
        assertTrue(kept(false, 0).watchedSince(episode.copy(played = true, playCount = 1)))
        assertFalse("watched years ago, and saved to be watched again", kept(true, 1).watchedSince(episode.copy(played = true, playCount = 1)))
        assertTrue(kept(true, 1).watchedSince(episode.copy(played = true, playCount = 2)))
    }
}
