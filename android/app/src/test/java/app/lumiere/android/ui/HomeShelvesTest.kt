package app.lumiere.android.ui

import app.lumiere.android.Sources
import app.lumiere.android.api.Item
import app.lumiere.android.api.ShowCounts
import app.lumiere.android.ui.cards.CardStyle
import app.lumiere.android.ui.cards.ProgressLook
import app.lumiere.android.ui.cards.Sheet
import app.lumiere.android.ui.cards.SpineTitle
import app.lumiere.android.ui.cards.line
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How Home's shelves are drawn, and what is said over them. The Mac's rules, checked the same way. */
class HomeShelvesTest {
    private fun library(id: String, name: String, kind: String?) = Item(id, name, "CollectionFolder", collectionType = kind)
    private val films = library("f", "Films", "movies"); private val shows = library("s", "Shows", "tvshows")
    private val anime = library("a", "Anime", "tvshows"); private val clips = library("c", "Tapes", null)
    private val all = listOf(films, shows, anime, clips)
    private fun rows(vararg keys: String) = keys.map { HomeRow(it, it, look = if (it.startsWith("top")) HomeRow.Look.Ranked else HomeRow.Look.Poster, cards = emptyList()) }
    private fun looks(by: Shelves, vararg keys: String) = shaped(rows(*keys), by).map { it.look }

    @Test fun `a library's own shelf wears its card, and shelves that mix them take turns with posters`() {
        val by = Shelves(libraries = all)
        assertEquals(listOf(HomeRow.Look.Cards, HomeRow.Look.Cards), looks(by, "recent f", "recent s"))
        assertEquals(listOf(HomeRow.Look.Cards, HomeRow.Look.Poster, HomeRow.Look.Cards), looks(by, "finish", "series", "because"))
        assertEquals("a Top 10 is posters, so what follows is not", HomeRow.Look.Cards, looks(by, "finish", "topfilms", "because").last())
    }

    @Test fun `loose videos are frames wherever they are, and posters are all there is when that is chosen`() {
        assertEquals(HomeRow.Look.Frames, looks(Shelves(varied = false, libraries = all), "recent c").single())
        assertEquals(HomeRow.Look.Poster, looks(Shelves(varied = false, libraries = all), "recent f").single())
        assertEquals(HomeRow.Look.Poster, looks(Shelves(libraries = all, cards = "f=Poster"), "recent f").single())
    }

    @Test fun `in the private room its shows are contact sheets, in turns`() {
        assertEquals(listOf(HomeRow.Look.Sheets, HomeRow.Look.Poster), looks(Shelves(inRoom = true, libraries = all), "recent s", "recent a"))
    }

    @Test fun `a shelf is headed as a programme is, unless that is off`() {
        assertEquals("NEW ARRIVALS", shaped(rows("recent f"), Shelves(libraries = all)).single().label)
        assertNull(shaped(rows("recent f"), Shelves(labels = false, libraries = all)).single().label)
    }

    @Test fun `each library has its card until another is chosen, and the usual one is not written down`() {
        assertEquals(listOf(CardStyle.Ticket, CardStyle.Tape, CardStyle.Volume), listOf(films, shows, anime).map { CardStyle.of(it, "") })
        val stored = CardStyle.storing(CardStyle.Cel, "f", "s=Unit")
        assertEquals(listOf(CardStyle.Cel, CardStyle.Unit), listOf(films, shows).map { CardStyle.of(it, stored) })
        assertEquals("s=Unit", CardStyle.storing(null, "f", stored))
        assertEquals("a style from a newer version", CardStyle.Ticket, CardStyle.of(films, "f=Hologram"))
        assertEquals(ProgressLook.Plain, ProgressLook.inUse(0, inRoom = true))
    }

    @Test fun `a contact sheet starts at the first not finished, and is always full`() {
        fun episodes(n: Int, watched: Int) = List(n) { Item("$it", "$it", "Episode", played = it < watched) }
        assertEquals(listOf("2", "3", "4", "5"), Sheet.of(episodes(8, 2)).frames.map { it.id })
        assertEquals(4, Sheet.of(episodes(8, 2)).more)
        assertEquals("on its last", listOf("4", "5", "6", "7"), Sheet.of(episodes(8, 7)).frames.map { it.id })
        assertEquals(listOf(2, 1), listOf(Sheet.of(episodes(3, 0)).columns, Sheet.of(episodes(1, 0)).columns))
    }

    private val today = LocalDate.of(2026, 12, 28)
    private fun left(minutes: Long, on: String) = Item("t", "Tides", "Movie", runtimeTicks = 6000L * 10_000_000, positionTicks = (100 - minutes) * 600_000_000, lastPlayed = on)

    @Test fun `what is said of your own library is true, or not said`() {
        assertEquals("You left Tides with ten minutes to go, yesterday.", CuratorNote.resume(listOf(left(10, "2026-12-27T12:00:00Z")), today))
        assertNull("nothing dated", CuratorNote.resume(listOf(left(10, "")), today))
        val new = List(4) { Item("$it", "$it", "Movie", dateCreated = "2026-12-26T12:00:00Z") }
        assertEquals("Four arrived this week.", CuratorNote.arrivals(new, today))
        assertNull("two are no news", CuratorNote.arrivals(new.take(2), today))
        assertEquals("Mostly from the 1990s.", CuratorNote.arrivals(List(5) { Item("$it", "$it", "Movie", year = 1990 + it) }, today))
        assertNull("one is not \"of these\"", CuratorNote.nextUp(new, setOf("0")))
        assertEquals("Two of these arrived since you last watched.", CuratorNote.nextUp(new, setOf("0", "1")))
    }

    @Test fun `counts and a spine in words`() {
        assertEquals("2 seasons · 24 episodes", ShowCounts(2, 24, 3).line)
        assertEquals("1 episode", ShowCounts(0, 1, 0).line)
        assertNull(SpineTitle.characters("Tides"))
        assertEquals(SpineTitle.MOST, SpineTitle.characters("あいうえおかきくけこ")?.size)
    }

    @Test fun `the damask repeats without a seam, and is thread and ground`() {
        val seen = (0 until DamaskPattern.WIDTH step 6).flatMap { x -> (0 until DamaskPattern.HEIGHT step 6).map { y -> DamaskPattern.thread(x.toDouble(), y.toDouble()) } }
        assertTrue(seen.all { it in 0.0..1.0 } && seen.any { it > 0.9 } && seen.count { it < 0.1 } > seen.size / 3)
        listOf(20.0, 77.0, 150.0).forEach { at ->
            assertEquals(DamaskPattern.thread(0.0, at), DamaskPattern.thread(DamaskPattern.WIDTH.toDouble(), at), 1e-6)
            assertEquals(DamaskPattern.thread(at, 0.0), DamaskPattern.thread(at, DamaskPattern.HEIGHT.toDouble()), 1e-6)
        }
    }

    /** It said the Mac wasn't answering whatever had happened, a device that had been signed out included. */
    @Test fun `regression - an older Home says what really went wrong`() {
        val notice = Sources.main("ui/HomeScreen.kt").substringAfter("fun BoxScope.OldNews(")
        assertTrue("\"\$problem This is what was saved.\"" in notice)
        assertTrue("isn't answering" !in notice)
    }
}
