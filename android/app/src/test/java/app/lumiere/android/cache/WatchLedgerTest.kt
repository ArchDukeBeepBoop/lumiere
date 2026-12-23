package app.lumiere.android.cache

import app.lumiere.android.FakeMac
import app.lumiere.android.FakeStore
import app.lumiere.android.Sources
import app.lumiere.android.api.Item
import java.time.OffsetDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchLedgerTest {
    private val ledger = WatchLedger(FakeStore())
    private val film = Item(id = "film", name = "Film", type = "Movie", positionTicks = 900)

    /** regression: the answer to an older report marked the newer place as heard, and it never reached the Mac. */
    @Test fun `regression - a late answer leaves the newer place waiting`() = runBlocking {
        ledger.position("film", 100, sent = false)
        assertFalse(ledger.flush { id, _ -> ledger.position(id, 500, sent = false); true })
        assertEquals(500L, ledger.get("film")?.ticks)
        assertEquals(1, ledger.waiting)
        assertTrue(ledger.flush { _, e -> e.ticks == 500L })
        assertEquals(0, ledger.waiting)
    }

    @Test fun `what the Mac has not heard is shown over what it says, until it has`() = runBlocking {
        ledger.position("film", 500, sent = false)
        assertEquals(500L, ledger.apply(film).positionTicks)
        ledger.flush { _, _ -> true }
        assertEquals(900L, ledger.apply(film).positionTicks)
        assertEquals("with no Mac to ask, this device's own", 500L, ledger.apply(film, trustServer = false).positionTicks)
    }

    @Test fun `a watched title starts again from the beginning`() {
        ledger.position("film", 500, sent = true)
        ledger.played("film", true, sent = false)
        assertEquals(film.copy(positionTicks = 0, played = true), ledger.apply(film))
    }

    /** regression: marks one person made with no connection were sent to the next person's account. */
    @Test fun `regression - another account starts with nothing waiting`() {
        ledger.played("film", true, sent = false)
        ledger.forget()
        assertEquals(0, ledger.waiting)
        assertEquals(film, ledger.apply(film))
    }

    // MARK: what the Mac is told once it answers

    private fun told(mac: FakeMac) = mac.asked.toList().filter { !it.startsWith("GET") }.map { it.substringBefore(" {") }

    /** regression: seen again with no connection, a film lost its place, and its old mark was sent and counted a second time. */
    @Test fun `regression - a film being watched again keeps its place and is not counted again`() = runBlocking {
        FakeMac().use { mac ->
            ledger.played("film", true, sent = true)
            ledger.position("film", 500, sent = false)
            assertEquals(film.copy(positionTicks = 500, played = true), ledger.apply(film.copy(played = true)))
            assertTrue(ledger.flush(mac.server, "me"))
            assertEquals(listOf("POST /Sessions/Playing/Stopped"), told(mac))
        }
    }

    @Test fun `watched with no connection, and begun again, the Mac hears of both`() = runBlocking {
        FakeMac().use { mac ->
            ledger.played("film", true, sent = false)
            ledger.position("film", 500, sent = false)
            assertTrue(ledger.flush(mac.server, "me"))
            assertEquals(listOf("POST /UserPlayedItems/film", "POST /Sessions/Playing/Stopped"), told(mac))
            assertTrue("nothing twice", ledger.flush(mac.server, "me"))
            assertEquals(2, told(mac).size)
        }
    }

    /** regression: a place kept here while the Mac was away was written over a newer one from another device. */
    @Test fun `regression - what was played on another device since is not written over`() = runBlocking {
        val later = OffsetDateTime.now().plusHours(1)
        FakeMac { """{"Id":"film","Name":"Film","Type":"Movie","UserData":{"LastPlayedDate":"$later"}}""" }.use { mac ->
            ledger.position("film", 500, sent = false)
            assertTrue(ledger.flush(mac.server, "me"))
            assertEquals(emptyList<String>(), told(mac))
            assertEquals(0, ledger.waiting)
        }
    }

    /** regression: a mark on a title since removed from the Mac waited to be sent for ever. */
    @Test fun `regression - nothing waits for a title the Mac no longer has`() = runBlocking {
        FakeMac { FakeMac.NONE }.use { mac ->
            ledger.played("film", true, sent = false)
            assertTrue(ledger.flush(mac.server, "me"))
            assertEquals(0, ledger.waiting)
        }
        FakeMac { null }.use { mac ->
            ledger.played("film", true, sent = false)
            assertFalse("a Mac in trouble is asked again", ledger.flush(mac.server, "me"))
            assertEquals(1, ledger.waiting)
        }
    }

    /** regression: a film marked as watched by mistake, and the mark taken back, had lost where it was left. */
    @Test fun `regression - a mark taken back brings the place back`() = runBlocking {
        FakeMac().use { mac ->
            ledger.setPlayed(mac.server, "film", true)
            ledger.putBack(mac.server, film)
            assertEquals(listOf("POST /UserPlayedItems/film", "DELETE /UserPlayedItems/film", "POST /Sessions/Playing/Stopped"), told(mac))
            assertEquals(film, ledger.apply(film.copy(positionTicks = 0, played = true), trustServer = false))
            assertEquals(0, ledger.waiting)
        }
    }

    /** regression: a title marked as unwatched on the Mac had its tick back on the TV while a place waited to be sent. */
    @Test fun `regression - an old mark is not shown over what the Mac says now`() {
        ledger.played("film", true, sent = true)
        ledger.position("film", 500, sent = false)
        assertEquals(film.copy(positionTicks = 500, played = false), ledger.apply(film))
        assertTrue("a saved copy may be older than the mark", ledger.apply(film, trustServer = false).played)
        ledger.played("film", true, sent = false)
        assertTrue("one the Mac hasn't heard is news", ledger.apply(film).played)
    }

    /** regression: the screensaver offered to resume a title that had been marked as watched since. */
    @Test fun `regression - a title has a place only for as long as it is part watched`() {
        assertTrue(ledger.holdsPlaceOf(film))
        ledger.played("film", true, sent = true)
        assertFalse(ledger.holdsPlaceOf(film))
        ledger.position("film", 300, sent = true)
        assertTrue("begun again", ledger.holdsPlaceOf(film))
        assertTrue(Sources.main("ui/Screensaver.kt").contains("state.ledger.holdsPlaceOf(it)"))
    }

    /** regression: 109 watched titles kept a place in their last seconds, and Play played only those. */
    @Test fun `regression - a title seen to its end begins again`() {
        val seen = film.copy(runtimeTicks = 1_000, positionTicks = 0, played = true)
        ledger.position("film", 990, sent = false)
        assertEquals(seen, ledger.apply(film.copy(runtimeTicks = 1_000)))
        ledger.position("film", 940, sent = false)
        assertEquals("a little is left", 940L, ledger.apply(film.copy(runtimeTicks = 1_000)).positionTicks)
    }
}
