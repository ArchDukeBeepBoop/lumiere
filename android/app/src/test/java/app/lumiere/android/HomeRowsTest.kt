package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.api.NextIn
import app.lumiere.android.ui.HomeExtras
import app.lumiere.android.ui.HomePlan
import app.lumiere.android.ui.HomeRow
import app.lumiere.android.ui.HomeTitles
import app.lumiere.android.ui.homeRows
import app.lumiere.android.ui.spotlightOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowsTest {
    private fun film(id: String, logo: Boolean = true) = Item(id, id, "Movie", backdropTag = "b", logoTag = if (logo) "l" else null)
    private fun episode(show: String, n: Int) = Item("$show$n", "Part $n", "Episode", seriesId = show, seriesName = show.uppercase(), indexNumber = n, parentIndexNumber = 1, backdropTag = "b")
    private val films = Item("films", "Films", "CollectionFolder", collectionType = "movies")
    private fun plan(merged: Boolean = true, order: List<String> = TvRows.all, most: Int = 0) =
        HomePlan(order, merged, most, play = { Screen.Player(it.id, null) }, open = { Screen.Detail(it.id) })
    private fun List<HomeRow>.of(key: String) = first { it.key == key }.cards.map { it.key }

    private val titles = HomeTitles(listOf(films), resume = listOf(episode("a", 3), film("half")), listed = listOf(film("wanted")),
        nextUp = listOf(episode("a", 4), episode("b", 1)), latest = listOf(films to listOf(film("new"), film("top"), episode("c", 1), episode("c", 2))))

    @Test fun `one row to go on with, each show in it once`() {
        assertEquals(listOf("a3", "half", "wanted", "b1"), homeRows(titles, HomeExtras(finish = listOf(episode("b", 1))), emptyList(), plan()).of("continue"))
    }

    @Test fun `or one for each kind, and none that is empty`() {
        val rows = homeRows(titles, HomeExtras(), emptyList(), plan(merged = false))
        assertEquals(listOf("continue", "listed", "nextup", "libraries", "recent films"), rows.map { it.key })
        assertEquals("a show under way is not next as well", listOf("b1"), rows.of("nextup"))
    }

    /** regression: a season added at once filled the row with one show. */
    @Test fun `regression - new episodes of a show are one card, which opens the show`() {
        val row = homeRows(titles, HomeExtras(), listOf(film("top")), plan()).first { it.key == "recent films" }
        assertEquals("what the spotlight has is left out", listOf("new", "c1"), row.cards.map { it.key })
        assertEquals("2 new episodes", row.cards[1].caption)
        assertEquals("C", row.cards[1].name)
        assertEquals(Screen.Detail("c"), row.cards[1].to())
    }

    @Test fun `the rows stand as they were arranged, and no more of them than asked for`() {
        assertEquals(listOf("recent films", "continue"), homeRows(titles, HomeExtras(), emptyList(), plan(order = listOf("recent", "franchise", "continue"))).map { it.key })
        assertEquals(listOf("continue"), homeRows(titles, HomeExtras(), emptyList(), plan(most = 1)).map { it.key })
        assertEquals("Continue Tides", homeRows(titles, HomeExtras(franchise = NextIn(film("next"), "Tides", null)), emptyList(), plan()).first { it.key == "franchise" }.title)
    }

    @Test fun `the spotlight is six new titles, those with a logo first, the same until Home is left`() {
        val new = List(9) { film("$it", logo = it >= 5) } + episode("a", 1) + Item("bare", "bare", "Movie")
        val six = spotlightOf(HomeTitles(emptyList(), latest = listOf(films to new)), seed = 7)
        assertEquals(6, six.size)
        assertTrue(six.take(4).all { it.logoTag != null })
        assertTrue("one with no picture can't be shown large", six.none { it.id == "bare" || it.isEpisode })
        assertEquals(six, spotlightOf(HomeTitles(emptyList(), latest = listOf(films to new)), seed = 7))
        assertEquals("episodes when there is nothing else", listOf("a1"), spotlightOf(HomeTitles(emptyList(), latest = listOf(films to listOf(episode("a", 1)))), 7).map { it.id })
    }

    /** regression: a collection pinned to Home was drawn without asking whose room it is. Each list of Home is asked about as it is drawn. */
    @Test fun `regression - every list of Home asks the room before it is drawn`() {
        val rows = Sources.main("ui/HomeRows.kt")
        fun lists(file: String, of: String) = Regex("""\n    val (\w+): """).findAll(Sources.main(file).substringAfter("data class $of(").substringBefore("\n)")).map { it.groupValues[1] }.toList()
        val titles = rows.substringAfter("fun HomeTitles.shownIn(").substringBefore("\n\n")
        val extras = rows.substringAfter("fun HomeExtras.shownIn(").substringBefore("\n\n")
        assertEquals(emptyList<String>(), lists("ui/HomeFeed.kt", "HomeTitles").filter { !titles.contains("$it = ") })
        assertEquals(emptyList<String>(), lists("ui/HomeExtras.kt", "HomeExtras").filter { !extras.contains("$it = ") })
        assertEquals(10, lists("ui/HomeExtras.kt", "HomeExtras").size)
    }
}
