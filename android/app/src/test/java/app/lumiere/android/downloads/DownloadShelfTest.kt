package app.lumiere.android.downloads

import app.lumiere.android.api.Item
import app.lumiere.android.api.Packed
import app.lumiere.android.api.TICKS_PER_SECOND
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadShelfTest {
    private val minute = 60 * TICKS_PER_SECOND
    private fun episode(n: Int, played: Boolean = false, at: Long = 0, season: Int = 1, show: String = "Harbour") = Item(id = "$show$season-$n", name = "Part $n", type = "Episode", seriesId = show,
        seriesName = show, seriesPrimaryTag = "tag", parentIndexNumber = season, indexNumber = n, runtimeTicks = 25 * minute, positionTicks = at * minute, played = played, libraryId = "shows")
    private fun film(name: String, played: Boolean = false) = Item(id = name, name = name, type = "Movie", runtimeTicks = 100 * minute, played = played, year = 1999)
    private fun here(item: Item, bytes: Long = 300_000_000, stage: Arrival.Stage = Arrival.Stage.Saved, come: Long = 0) =
        Here(Download(item.id, 0, File(item.id), item, bytes), item, Arrival(stage, come = come))
    private fun shelf(vararg all: Here) = DownloadShelf(all.toList()) { 0 }

    @Test fun `a show is one card that says how much of it is here`() {
        val shelf = shelf(here(episode(1, played = true)), here(episode(2)), here(episode(3)), here(film("Film")))
        assertEquals(listOf("3 episodes, 2 unwatched"), shelf.shows.map { it.line })
        assertEquals(listOf("Film"), shelf.films.map { it.id })
        val show = shelf.shows.single().show
        assertEquals(listOf("Harbour", "Harbour", "Series", "tag", "shows"), listOf(show.id, show.name, show.type, show.primaryTag, show.libraryId))
        assertEquals("1 episode", shelf(here(episode(2))).shows.single().line)
        assertEquals("2 episodes, watched", shelf(here(episode(1, true)), here(episode(2, true))).shows.single().line)
    }

    @Test fun `the page says how long what is here lasts`() {
        assertEquals("2 hr 20 min to watch · 900 MB", shelf(here(episode(1, played = true)), here(episode(2)), here(film("Film")).let { it.copy(item = it.item.copy(positionTicks = 0, runtimeTicks = 115 * minute)) }).about)
        assertEquals("15 min to watch · 300 MB", shelf(here(episode(1, at = 10))).about)
        assertEquals("All watched · 300 MB", shelf(here(episode(1, played = true))).about)
    }

    @Test fun `regression - short clips not yet seen are not called watched`() {
        fun clip(n: Int, seconds: Long) = film("Clip $n").copy(runtimeTicks = seconds * TICKS_PER_SECOND)
        assertEquals("Less than a minute to watch · 300 MB", shelf(here(clip(1, 40))).about)
        assertEquals("2 min to watch · 900 MB", shelf(here(clip(1, 40)), here(clip(2, 50)), here(clip(3, 30))).about)
        assertEquals(2, Batch("Clips", "Clips", listOf(clip(1, 40), clip(2, 50), clip(3, 30)), 0).minutes)
    }

    @Test fun `what is on its way is not on the shelf`() {
        val shelf = shelf(here(episode(1)), here(episode(2), stage = Arrival.Stage.Coming), here(episode(3), stage = Arrival.Stage.Failed))
        assertEquals(listOf("Harbour1-1"), shelf.saved.map { it.id })
        assertEquals(2, shelf.coming.size)
        val way = OnItsWay(listOf(here(episode(1), 1_000, Arrival.Stage.Coming, 500), here(episode(2), 3_000, Arrival.Stage.Waiting, 500), here(episode(3), 9_000, Arrival.Stage.Failed)))
        assertEquals(0.25f, way.share)
        assertEquals(listOf(1, 2), listOf(way.failed.size, way.moving.size))
        assertTrue(OnItsWay(way.these.drop(1)).isWaiting)
    }

    // Seen: a trip of 46 went from 4% to 1% as its small titles were finished and left the count.
    @Test fun `regression, the bar never goes back when a title is finished`() {
        val (small, large) = here(episode(1), 1_000) to here(episode(2), 3_000, Arrival.Stage.Coming, 100)
        assertEquals(0.275f, OnItsWay(listOf(large), done = listOf(small)).share)
        assertEquals("what is coming leads", large, OnItsWay(listOf(here(episode(3), 1, Arrival.Stage.Waiting), large)).moving.first())
        val together = Together()
        together.look(mapOf("old" to Arrival(Arrival.Stage.Saved), "a" to Arrival(Arrival.Stage.Coming), "b" to Arrival(Arrival.Stage.Waiting)))
        together.look(mapOf("a" to Arrival(Arrival.Stage.Saved), "b" to Arrival(Arrival.Stage.Coming)))
        assertEquals(listOf(true, true, false), listOf("a", "b", "old").map { it in together })
        together.look(mapOf("a" to Arrival(Arrival.Stage.Saved), "b" to Arrival(Arrival.Stage.Saved)))
        assertFalse("the next lot begins at nothing", "a" in together)
    }

    @Test fun `the time left goes by what came lately`() {
        val pace = Pace(over = 20_000)
        assertNull(pace.timeFor(1_000))
        pace.look(0, 0); pace.look(1_000_000, 1_000)
        assertNull("too soon to say", pace.timeFor(1_000))
        for (second in 2..60L) pace.look(second * 1_000_000, second * 1_000)
        assertEquals("About 6 min left", pace.timeFor(360_000_000))
        assertEquals("Less than a minute left", pace.timeFor(5_000_000))
        // One finished and went off the list: not a pace going backwards.
        pace.look(2_000_000, 61_000)
        assertNull(pace.timeFor(360_000_000))
    }

    @Test fun `a batch says which episodes it holds`() {
        fun which(vararg items: Item) = Batch.of(items.map { it to 1L }).single().which
        assertEquals("Season 2, episodes 3 to 5", which(episode(3, season = 2), episode(4, season = 2), episode(5, season = 2)))
        assertEquals("Season 1, episode 7", which(episode(7)))
        assertEquals("2 episodes", which(episode(3), episode(5)))
        assertEquals("2 episodes", which(episode(3), episode(1, season = 2)))
        assertEquals("1999", which(film("Film")))
    }

    @Test fun `room is made of the watched first, and the largest of those`() {
        val clearing = Clearing(listOf(here(episode(1, played = true)), here(episode(2)), here(film("Small", true), 100), here(film("Big"), 5_000_000_000), here(film("Coming", true), 1, Arrival.Stage.Coming)))
        assertEquals(listOf("Harbour", "Small"), clearing.watched.map { it.id })
        assertEquals(listOf("Big", "Harbour"), clearing.unwatched.map { it.id })
    }

    @Test fun `a trip counts what is here already and what was taken out again`() {
        val packed = (1..4).map { Packed(episode(it), 300_000_000) } + Packed(film("Film"), 2_000_000_000)
        val trip = Trip(240, here = 50, packed)
        assertEquals("5 titles, 3 hr 20 min, 3.2 GB", trip.about)
        assertEquals("ten minutes over is full", 0, trip.short)
        val without = trip.taking("Film", false)
        assertEquals(listOf("4 titles, 1 hr 40 min, 1.2 GB", 90L), listOf(without.about, without.short))
        assertEquals(trip.about, without.taking("Film", true).about)
        assertEquals("the same title twice is one", 5, trip.with(packed).titles.size)
    }
}
