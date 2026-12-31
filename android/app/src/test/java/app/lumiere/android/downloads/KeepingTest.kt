package app.lumiere.android.downloads

import app.lumiere.android.FakeMac
import app.lumiere.android.FakeStore
import app.lumiere.android.Sources
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.downloads.KeptShows
import app.lumiere.android.player.Compatibility
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepingTest {
    private fun episode(n: Int, played: Boolean = false, position: Long = 0, season: Int = 1, times: Int = if (played) 1 else 0) =
        Item(id = "s${season}e$n", name = "Part $n", type = "Episode", seriesId = "show", parentIndexNumber = season, indexNumber = n, played = played, positionTicks = position, playCount = times)
    private fun saved(item: Item, kept: Boolean = true) = Download(item.id, 0, File(item.id), item, kept = kept)
    private fun ids(items: List<Item>) = items.map { it.id }

    @Test fun `the next ones follow the last one watched`() {
        val show = listOf(episode(1, season = 0)) + (1..8).map { episode(it, played = it <= 3) }
        assertEquals(listOf("s1e4", "s1e5", "s1e6"), ids(upcoming(show, 3)))
        assertEquals("one skipped long ago isn't next", listOf("s1e5"), ids(upcoming(listOf(episode(1, true), episode(2), episode(4, true), episode(5)), 1)))
        assertEquals("the one part way through is", listOf("s1e2", "s1e5"), ids(upcoming(listOf(episode(1, true), episode(2, position = 5), episode(4, true), episode(5)), 2)))
        assertEquals("a show not begun starts at its start, not with a special", listOf("s1e1"), ids(upcoming(listOf(episode(1, season = 0), episode(1)), 1)))
        assertEquals(emptyList<String>(), ids(upcoming(listOf(episode(1, true)), 3)))
    }

    @Test fun `a kept show is brought up to its next episodes, and gives back those watched`() {
        val show = (1..8).map { episode(it, played = it <= 3) }
        val plan = keeping(show, 3, listOf(saved(episode(2)), saved(episode(3), kept = false), saved(episode(4))))
        assertEquals(listOf("s1e5", "s1e6"), ids(plan.fetch))
        assertEquals("one saved by hand stays", listOf("s1e2"), plan.drop.map { it.id })
    }

    @Test fun `one that the Mac no longer lists is not taken for watched`() {
        assertEquals(emptyList<String>(), keeping(listOf(episode(5)), 1, listOf(saved(episode(4)))).drop.map { it.id })
    }

    @Test fun `the shows kept are remembered`() {
        val store = FakeStore()
        KeptShows(store).run { keep(KeptShow("b", "Winter", null, 5)); keep(KeptShow("a", "Harbour\nLights", "shows", 3)); keep(KeptShow("c", "Gone", null, 2)); keep(KeptShow("c", "Gone", null, 0)) }
        assertEquals(listOf(KeptShow("a", "Harbour\nLights", "shows", 3), KeptShow("b", "Winter", null, 5)), KeptShows(store).shows)
        assertEquals(listOf(3, 0), KeptShows(store).run { listOf(count("a"), count("c")) })
        KeptShows(store).forgetAll()
        assertEquals(emptyList<KeptShow>(), KeptShows(store).shows)
        assertTrue("not kept for the next account", "KeptShows.of(app).forgetAll()" in Sources.body(Sources.main("AppState.kt"), "fun signOut()"))
    }

    /** regression: with no limit set, a full device was told that Settings lets downloads use 0 GB; and one with 200 MB left was filled to the last byte. */
    @Test fun `regression - there is room for what fits on the device and in the limit`() {
        val gb = 1_000_000_000L
        assertEquals("a reserve stays free", 9 * gb, Downloads.room(free = 10 * gb, coming = 0, used = 0, capGb = 0))
        assertEquals("and what is on its way is spoken for", 5 * gb, Downloads.room(10 * gb, coming = 4 * gb, used = 6 * gb, capGb = 0))
        assertEquals(2 * gb, Downloads.room(10 * gb, 0, used = 6 * gb, capGb = 8))
        assertEquals(0, Downloads.room(gb / 5, 0, 0, 0))
        assertFalse("0 GB" in Saver.noRoom(0))
        assertTrue("8 GB" in Saver.noRoom(8))
    }

    @Test fun `what came of several is told in one go`() {
        val ok = Saving.Started()
        val cant = Saving.CantPlay("This device can't decode AV1 video.")
        val full = Saving.NoRoom("There's no room for it.")
        assertEquals("Downloading 2 episodes", told(listOf(ok, ok), "episode"))
        assertEquals("Downloading 1 episode. There's no room for the rest.", told(listOf(ok, full), "episode"))
        assertEquals("Downloading 1 title. This device can't play 2 of them.", told(listOf(ok, cant, cant), "title"))
        assertEquals(cant.why, told(listOf(cant, cant), "title"))
        assertEquals(full.why, told(listOf(full), "title"))
    }

    /** regression: a saved title whose only sound this device can't decode played silent, and nobody had said so. */
    @Test fun `regression - sound that needs the Mac is known before it is missed`() {
        fun film(vararg codecs: String) = Item(id = "f", name = "f", type = "Movie", streams = codecs.mapIndexed { i, c -> MediaStream(i, "Audio", null, null, c, isDefault = i == 0, isExternal = false) })
        val able = { codec: String? -> codec == "aac" }
        assertTrue(Compatibility.soundNeedsMac(film("truehd", "dts"), able))
        assertFalse("another track will do", Compatibility.soundNeedsMac(film("truehd", "aac"), able))
        assertFalse("no sound at all is no trouble", Compatibility.soundNeedsMac(film(), able))
        runBlocking {
            val item = film("truehd")
            val gone = FakeMac { "{}" }.use { mac ->
                assertTrue("the Mac makes it up while it answers", Compatibility.converts(item, item.streams[0], saved = true, mac.server, able))
                mac.server
            }
            assertFalse("and it plays silent when it doesn't", Compatibility.converts(item, item.streams[0], saved = true, gone, able))
            assertTrue(Compatibility.converts(item, item.streams[0], saved = false, gone, able))
        }
    }
}
