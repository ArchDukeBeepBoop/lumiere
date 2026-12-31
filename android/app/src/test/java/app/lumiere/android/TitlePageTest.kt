package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Person
import app.lumiere.android.player.startOf
import app.lumiere.android.ui.badgesOf
import app.lumiere.android.ui.episodeCaption
import app.lumiere.android.ui.fileFactsOf
import app.lumiere.android.ui.growth
import app.lumiere.android.ui.inSeasonOrder
import app.lumiere.android.ui.opensAt
import app.lumiere.android.ui.partOf
import app.lumiere.android.ui.playsOverAPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlePageTest {
    private fun season(n: Int?, name: String = "Season $n") = Item(id = name, name = name, type = "Season", indexNumber = n)
    private fun episode(id: String, played: Boolean = false, n: Int? = 1, ticks: Long = 0) =
        Item(id = id, name = id, type = "Episode", indexNumber = n, played = played, positionTicks = ticks, runtimeTicks = 24L * 60 * 10_000_000)
    private fun video(codec: String, bits: Int, hdr: Boolean = false, width: Int = 1920) =
        MediaStream(index = 0, type = "Video", language = null, title = null, codec = codec, isDefault = true, isExternal = false, width = width, height = width * 9 / 16, bitDepth = bits, isHdr = hdr)

    @Test fun `specials come last, whichever way the seasons are turned`() {
        val all = listOf(season(0, "Specials"), season(1), season(2))
        assertEquals(listOf("Season 1", "Season 2", "Specials"), inSeasonOrder(all, newestFirst = false).map { it.name })
        assertEquals(listOf("Season 2", "Season 1", "Specials"), inSeasonOrder(all, newestFirst = true).map { it.name })
    }

    @Test fun `a season opens on the next to watch, else the first not watched, else its first`() {
        val all = listOf(episode("a", played = true), episode("b"), episode("c"))
        assertEquals(2, opensAt(all, "c"))
        assertEquals("of another season", 1, opensAt(all, "z"))
        assertEquals(1, opensAt(all, null))
        assertEquals(0, opensAt(all.map { it.copy(played = true) }, null))
    }

    @Test fun `regression - a show goes on where it was left, though nothing before it was watched`() {
        val all = (1..4).map { episode("$it", n = it).copy(parentIndexNumber = 1) }
        val left = all.map { if (it.id == "3") it.copy(positionTicks = 9, lastPlayed = "2026-12-29") else if (it.id == "2") it.copy(positionTicks = 9, lastPlayed = "2026-12-01") else it }
        assertEquals("the one left last", "3", startOf(left)?.id)
        assertEquals("one watched again to its end is not left", "1", startOf(all.map { if (it.id == "3") it.copy(positionTicks = 9, played = true) else it })?.id)
    }

    /** The Mac names no next episode of a show nobody has started, and lists its specials first: 159 shows opened with one. */
    @Test fun `regression - a new show starts with its first episode, not a special`() {
        val special = episode("special").copy(parentIndexNumber = 0)
        val one = episode("one").copy(parentIndexNumber = 1)
        val two = episode("two", n = 2).copy(parentIndexNumber = 1)
        fun seen(e: Item) = e.copy(played = true)
        assertEquals("one", startOf(listOf(special, one, two))?.id)
        assertEquals("two", startOf(listOf(special, seen(one), two))?.id)
        assertEquals("the special is all that is left", "special", startOf(listOf(special, seen(one), seen(two)))?.id)
        assertEquals("watched whole, it starts over", "one", startOf(listOf(seen(special), seen(one), seen(two)))?.id)
        assertEquals("one with nothing but specials", "special", startOf(listOf(special))?.id)
        assertEquals(null, startOf(emptyList()))
    }

    @Test fun `regression - a clip is never 0 min long`() {
        assertEquals("1 min", episode("clip").copy(runtimeTicks = 8L * 10_000_000).length)
        assertEquals("24 min", episode("e").length)
        assertEquals(null, episode("unknown").copy(runtimeTicks = 0).length)
    }

    @Test fun `regression - a picture as wide as the page doesn't run over its edges when it is chosen`() {
        assertEquals("a poster", 1.1f, growth(1.1f, 150f), 0f)
        assertTrue("the library's wide picture", 848f * (growth(1.1f, 848f) - 1f) <= 32.01f)
    }

    /** 31,540 of the library's 10-bit videos are ordinary ones, and said HDR. */
    @Test fun `regression - a ten-bit picture is not HDR for being one`() {
        fun badges(stream: MediaStream) = badgesOf(Item(id = "f", name = "f", type = "Movie", streams = listOf(stream)))
        assertEquals(listOf("HD"), badges(video("hevc", 10)))
        assertEquals(listOf("4K", "HDR"), badges(video("hevc", 10, hdr = true, width = 3840)))
        assertEquals(listOf("Video" to "HEVC · 1920 × 1080 · 10-bit"), fileFactsOf(listOf(video("hevc", 10))))
    }

    @Test fun `regression - the spotlight's preview plays ordinary ten-bit files, not HDR nor ten-bit H264`() {
        assertTrue(playsOverAPage(video("hevc", 10)))
        assertTrue(playsOverAPage(video("h264", 8)))
        assertFalse(playsOverAPage(video("hevc", 10, hdr = true)))
        assertFalse(playsOverAPage(video("h264", 10)))
    }

    @Test fun `what someone did is said in words`() {
        fun person(role: String?, type: String?) = Person("p", "Name", role, type, null)
        assertEquals("Neo", partOf(person("Neo", "Actor")))
        assertEquals("Guest star", partOf(person("", "GuestStar")))
        assertEquals("Director", partOf(person(null, "Director")))
    }

    @Test fun `an episode's caption is its number, and its length or what is left of it`() {
        assertEquals("Episode 4 · 24 min", episodeCaption(episode("e", n = 4)))
        assertEquals("Episode 4 · 12 min left", episodeCaption(episode("e", n = 4, ticks = 12L * 60 * 10_000_000)))
        assertEquals("Special · 24 min", episodeCaption(episode("e", n = null)))
    }

    /** Two episodes in the library credit one person twice, and opening either closed the TV's app. */
    @Test fun `regression - the cast is listed without keys, since one person can be credited twice`() {
        for (page in listOf("tv/TitleRows.kt", "ui/DetailPhone.kt")) {
            val line = Sources.main(page).lines().first { "people.take(" in it }
            assertFalse(page, "key" in line)
        }
    }

    @Test fun `regression - a season is marked and saved only once its own episodes are the ones shown`() {
        val page = Sources.main("ui/TitlePage.kt")
        for (fn in listOf("fun markSeason(", "fun saveSeason(")) assertTrue(fn, "episodesOf" in Sources.body(page, fn))
    }
}
