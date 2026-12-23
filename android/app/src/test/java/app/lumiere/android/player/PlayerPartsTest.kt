package app.lumiere.android.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.Sources
import app.lumiere.android.api.ServerError
import java.io.IOException
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPartsTest {
    @Test fun `the sleep timer stops the film once`() {
        SleepTimer.set(30)
        assertEquals("30 min left", SleepTimer.label.replace("29", "30"))
        assertFalse(SleepTimer.ran())
        assertFalse("minutes, not this episode", SleepTimer.endsHere())
        assertTrue(SleepTimer.ran(System.currentTimeMillis() + 31 * 60_000))
        assertFalse(SleepTimer.ran(System.currentTimeMillis() + 32 * 60_000))
        assertEquals("Off", SleepTimer.label)
        SleepTimer.set(SleepTimer.EPISODE)
        assertEquals("End of Episode", SleepTimer.label)
        assertTrue(SleepTimer.endsHere())
        assertFalse(SleepTimer.endsHere())
    }

    /** regression: near either end of the bar the time parted from the marker it belongs to, by half of the widest it could be. */
    @Test fun `regression - the time while scrubbing stays over the marker to the ends of the bar`() {
        assertEquals("over the marker", 1_760, leftOf(1_800, 80, 1_860))
        assertEquals("stopped by the end itself", 1_780, leftOf(1_850, 80, 1_860))
        assertEquals(0, leftOf(10, 80, 1_860))
        assertEquals("wider than the bar", 0, leftOf(10, 80, 60))
    }

    @Test fun `night sound keeps to the night`() {
        assertEquals(listOf(22, 23, 0, 1, 2, 3, 4, 5), ((22..23) + (0..21)).filter(Sound::isLate))
    }

    @Test fun `a title that can't be opened says whose doing it was`() {
        assertTrue(whyNotFound(IOException("timeout"), isTv = false).startsWith("Can't reach the Mac. Check that this phone"))
        assertEquals("The server answered 404.", whyNotFound(ServerError("The server answered 404.", 404), isTv = true))
    }

    // isPlaying is false while a film loads: the button said Play, and pressing it told a film about to play to play.
    @Test fun `regression - while the film loads, Play-Pause pauses it`() {
        assertFalse(offersPlay(playWhenReady = true, state = Player.STATE_BUFFERING, suppressed = false))
        assertFalse(offersPlay(playWhenReady = true, state = Player.STATE_READY, suppressed = false))
        // Paused, stopped or over, it offers Play; and while something else holds the sound, as Media3's own controls do.
        assertTrue(offersPlay(playWhenReady = false, state = Player.STATE_BUFFERING, suppressed = false))
        assertTrue(offersPlay(playWhenReady = true, state = Player.STATE_ENDED, suppressed = false))
        assertTrue(offersPlay(playWhenReady = true, state = Player.STATE_IDLE, suppressed = false))
        assertTrue(offersPlay(playWhenReady = true, state = Player.STATE_READY, suppressed = true))
    }

    // Until the file told its length the bar stood at its end, "−0:00" beside it, and a tap on it went to the start.
    @Test fun `regression - the film's length is the server's until the file tells its own`() {
        var known = C.TIME_UNSET
        val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExoPlayer::class.java)) { _, asked, _ ->
            when (asked.name) { "getDuration" -> known; "getCurrentPosition" -> 0L; else -> error("not needed here: ${asked.name}") }
        } as ExoPlayer
        val clock = Clock(player).apply { runtime = 600.0 }
        assertEquals(600.0, clock.duration(), 0.0)
        known = 598_400
        assertEquals(598.4, clock.duration(), 0.0)
        // Converted, the stream's own length is only what is left of the film.
        clock.restartAt = {}
        assertEquals(600.0, clock.duration(), 0.0)
        assertTrue(Sources.body(Sources.main("player/Film.kt"), "suspend fun load").contains("item = found\n        clock.runtime = "))
    }

    /** regression: read from another thread the player throws, and every phone was told that nothing plays. */
    @Test fun `regression - the phone remote asks the player on the main thread`() {
        assertTrue(Sources.body(Sources.main("remote/RemoteHost.kt"), "fun pushState").contains("withContext(Dispatchers.Main) { (player?.state"))
    }

    /** The Director's word, 2026-11-12: no scrubbing previews, and none are to come back. */
    @Test fun `there are no scrubbing previews`() {
        val found = (Sources.kotlin("main") + Sources.kotlin("quest")).filter { it.readText().contains("trickplay", ignoreCase = true) }
        assertEquals(emptyList<String>(), found.map { it.name })
    }
}
