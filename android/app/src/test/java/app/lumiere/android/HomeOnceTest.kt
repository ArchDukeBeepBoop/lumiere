package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.ui.HomeNews
import app.lumiere.android.ui.HomeOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeOnceTest {
    private fun ep(id: String, show: String) = Item(id = id, name = id, type = "Episode", seriesId = show)
    private fun film(id: String) = Item(id = id, name = id, type = "Movie")

    /** regression: a show half-way through an episode sat on Continue Watching and on Next Up at once. */
    @Test fun `regression - Next Up leaves out what Continue Watching shows`() {
        val resume = listOf(ep("e3", "showA"), film("filmX"))
        val next = listOf(ep("e3", "showA"), ep("e4", "showA"), ep("b1", "showB"))
        assertEquals(listOf("b1"), HomeOnce.nextUp(next, resume).map { it.id })
    }

    @Test fun `Recently Added leaves out what the spotlight shows`() {
        assertEquals(listOf("b"), HomeOnce.recent(listOf(film("a"), film("b")), listOf(film("a"))).map { it.id })
    }

    @Test fun `news is said only when true`() {
        assertNull(HomeNews.line(0, null))
        assertEquals("1 new episode of shows you are watching", HomeNews.line(1, null))
        assertEquals("3 new episodes of shows you are watching · next in its series: Kizumonogatari", HomeNews.line(3, "Kizumonogatari"))
        assertEquals("Next in its series: Kizumonogatari", HomeNews.line(0, "Kizumonogatari"))
    }

    @Test fun `new episodes are Next Up's that were just added`() {
        val next = listOf(ep("e4", "showA"), ep("b1", "showB"))
        assertEquals(1, HomeNews.newEpisodes(next, listOf(ep("e4", "showA"), film("new film"), ep("z9", "showZ"))))
    }
}
