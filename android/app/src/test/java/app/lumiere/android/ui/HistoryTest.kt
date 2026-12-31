package app.lumiere.android.ui

import app.lumiere.android.api.Item
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private fun film(id: String, on: String?) = Item(id = id, name = id, type = "Movie", lastPlayed = on)

    @Test fun `history is told by day, then by month`() {
        val days = HistoryDays.of(listOf(film("a", "2026-12-29T08:00:00Z"), film("b", "2026-12-29T01:00:00Z"), film("c", "2026-12-28T23:00:00Z"),
            film("d", "2026-12-25T20:00:00Z"), film("e", "2026-12-02T20:00:00Z"), film("f", "2025-12-30T20:00:00Z"), film("never", null)),
            LocalDate.of(2026, 12, 29), ZoneOffset.UTC)
        assertEquals(listOf("Today", "Yesterday", "Friday", "December", "December 2025"), days.map { it.first })
        assertEquals("one without a date was never watched", listOf("a", "b", "c", "d", "e", "f"), days.flatMap { it.second }.map { it.id })
    }

    @Test fun `a show's name finds its episodes`() {
        val one = Item(id = "1", name = "The Arrival", type = "Episode", seriesName = "Example Show")
        assertTrue(HistoryDays.finds(one, "example arr"))
        assertTrue("nothing asked for", HistoryDays.finds(one, " "))
        assertFalse(HistoryDays.finds(one, "example film"))
    }

    @Test fun `Unfinished is what was begun and not seen to its end`() {
        val begun = film("begun", "2026-12-01T00:00:00Z")
        val seen = begun.copy(id = "seen", played = true)
        assertEquals(listOf(begun), listOf(begun, seen).filter(HistoryKind.Unfinished.keeps))
        assertEquals(listOf(seen), listOf(begun, seen).filter(HistoryKind.Finished.keeps))
    }
}
