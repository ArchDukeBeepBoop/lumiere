package app.lumiere.android.player

import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.FakeMac
import app.lumiere.android.FakeStore
import app.lumiere.android.Screen
import app.lumiere.android.Sources
import app.lumiere.android.cache.WatchLedger
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReporterTest {
    private val mac = FakeMac()
    private val ledger = WatchLedger(FakeStore())
    private var seconds = 0L

    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExoPlayer::class.java)) { _, asked, _ ->
        when (asked.name) {
            "getCurrentPosition" -> seconds * 1_000
            "getDuration" -> 5_400_000L
            "isPlaying" -> true
            else -> error("not needed here: ${asked.name}")
        }
    } as ExoPlayer
    private val reporter = Reporter(mac.server, Clock(player), ledger, CoroutineScope(Dispatchers.IO))

    @After fun close() = mac.close()

    private fun waitFor(what: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!what()) delay(5) } }
    private fun ticks(s: Long) = s * 10_000_000

    /** regression: a title that could not be opened was reported as stopped at 0, which wrote over where it had been left. */
    @Test fun `regression - nothing is said of a title that never began`() {
        ledger.position("film", ticks(900), sent = true)
        reporter.progress()
        reporter.stopped(finished = false)
        runBlocking { delay(100) }
        assertEquals(emptyList<String>(), mac.asked)
        assertEquals(ticks(900), ledger.get("film")?.ticks)
    }

    /** regression: the screensaver offered to resume a title that can't be played here, and one left for the next episode. */
    @Test fun `regression - only a title that is under way is offered back`() {
        assertFalse(reporter.telling)
        reporter.started("film")
        assertTrue(reporter.telling)
        reporter.stopped(finished = true)
        assertFalse(reporter.telling)
        assertTrue(Sources.main("player/Film.kt").contains("item?.takeIf { reporter.telling && !isPrivate && !moment.watched }?.let { Idle.leftOff = it }"))
    }

    @Test fun `where it was left is told once, and kept here too`() {
        reporter.started("film")
        waitFor { mac.asked.size == 1 }
        seconds = 42
        reporter.stopped(finished = false)
        reporter.stopped(finished = false)
        waitFor { ledger.get("film") != null }
        assertEquals(ticks(42), ledger.get("film")?.ticks)
        assertEquals(false, ledger.get("film")?.pending)
        assertEquals(listOf("POST /Sessions/Playing", "POST /Sessions/Playing/Stopped"), mac.asked.map { it.substringBefore(" {") })
    }

    @Test fun `played to its end, it is watched`() {
        reporter.started("film")
        reporter.stopped(finished = true)
        waitFor { ledger.get("film")?.played == true }
        assertEquals(0L, ledger.get("film")?.ticks)
    }

    private fun said() = mac.asked.toList().map { it.substringBefore(" {") }

    /** regression: marked at the credits and again at the end, every episode watched here counted as two. */
    @Test fun `regression - one watching is counted once`() {
        reporter.started("film")
        reporter.watched()
        reporter.watched()
        reporter.stopped(finished = true)
        waitFor { "POST /Sessions/Playing/Stopped" in said() && ledger.get("film")?.played == true }
        runBlocking { delay(100) }
        assertEquals(1, said().count { it == "POST /UserPlayedItems/film" })
        reporter.started("film")
        reporter.watched()
        waitFor { said().count { it == "POST /UserPlayedItems/film" } == 2 }
    }

    /** regression: left in its credits, a film was watched and yet offered to go on from there. */
    @Test fun `regression - a finished title starts from the beginning the next time`() {
        reporter.started("film")
        seconds = 5_390
        reporter.stopped(finished = true)
        waitFor { "POST /Sessions/Playing/Stopped" in said() }
        val told = mac.asked.toList().first { "Stopped" in it }
        assertEquals(told, 0L, JSONObject(told.substring(told.indexOf('{'))).getLong("PositionTicks"))
    }

    @Test fun `with no Mac, where it was left waits here to be told`() {
        val gone = FakeMac().apply { close() }
        Reporter(gone.server, Clock(player), ledger, CoroutineScope(Dispatchers.IO)).apply { started("film"); seconds = 7; stopped(finished = false) }
        waitFor { ledger.get("film") != null }
        assertEquals(1, ledger.waiting)
        assertEquals(ticks(7), ledger.get("film")?.ticks)
    }

    /** regression: the title just played, opened again, was handed the player that had been let go, and showed nothing. */
    @Test fun `regression - the same title opened again is another showing`() {
        assertNotEquals(Screen.Player("film", 0.0), Screen.Player("film", 0.0))
    }
}
