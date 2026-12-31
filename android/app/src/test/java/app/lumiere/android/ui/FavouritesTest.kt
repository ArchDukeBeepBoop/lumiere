package app.lumiere.android.ui

import app.lumiere.android.api.Item
import app.lumiere.android.holds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FavouritesTest {
    private fun film(id: String, at: Long = 0, played: Boolean = false, last: String? = null) = Item(id = id, name = id, type = "Movie", positionTicks = at, played = played, lastPlayed = last)

    @Test fun `each title is on the shelf that says where it stands`() {
        val shelves = FavouriteShelves.of(listOf(
            film("untouched"), film("begun", at = 5, last = "2026-12-01"), film("seen", played = true, last = "2026-12-02"),
            Item(id = "show", name = "Example Show", type = "Series", episodes = 10, episodesWatched = 4, lastPlayed = "2026-12-20"),
            Item(id = "new", name = "Another", type = "Series", episodes = 10, episodesWatched = 0),
            Item(id = "e2", name = "Two", type = "Episode", seriesName = "Example Show", parentIndexNumber = 1, indexNumber = 2),
            Item(id = "e1", name = "One", type = "Episode", seriesName = "Example Show", parentIndexNumber = 1, indexNumber = 1),
            Item(id = "album", name = "First Light", type = "MusicAlbum")), day = 1)
        assertEquals("newest first", listOf("show", "begun"), shelves.keepGoing.map { it.id })
        assertEquals(setOf("untouched", "new"), shelves.waiting.map { it.id }.toSet())
        assertEquals("in the show's order", listOf("e1", "e2"), shelves.episodes.map { it.id })
    }

    @Test fun `what waits is in one order all day, and another tomorrow`() {
        val films = (1..30).map { film("f$it") }
        fun on(day: Long) = FavouriteShelves.of(films.shuffled(), day).waiting.map { it.id }
        assertEquals("however the Mac lists them", on(100), on(100))
        assertNotEquals(on(100), on(101))
    }

    /** A page headed by shelves scrolled to nothing on the TV: the remote went down it out of sight. */
    @Test fun `regression - the TV follows the remote through the shelves above a wall`() =
        holds("ui/Browse.kt", "if (tv && !headed) SteeredGrid(", "headed -> CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Reach), content = cards)")

    @Test fun `regression - home videos are not cut to the shape of a poster on the phone`() =
        holds("ui/LibraryScreen.kt", "ofVideos = view.collectionType.isNullOrEmpty()", "if (ofVideos) ItemCard(item, server, CardShape.Wide")
}
