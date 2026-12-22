package app.lumiere.android.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {
    /** regression: 1.306.1108 burned subtitles in inside the Quest's theater, and the film played as sound alone. */
    @Test fun `regression - nothing is burned in or drawn by libass in the theater`() {
        assertEquals(Playback.SubtitleMode(burnIn = false, styled = false), Playback.subtitleMode(burnAsked = true, inTheater = true, refused = false))
        assertEquals(Playback.SubtitleMode(burnIn = false, styled = false), Playback.subtitleMode(burnAsked = false, inTheater = true, refused = false))
    }

    @Test fun `elsewhere burned in when asked, unless the file refused it`() {
        assertEquals(Playback.SubtitleMode(burnIn = true, styled = true), Playback.subtitleMode(true, inTheater = false, refused = false))
        assertEquals(Playback.SubtitleMode(burnIn = false, styled = true), Playback.subtitleMode(true, inTheater = false, refused = true))
        assertEquals(Playback.SubtitleMode(burnIn = false, styled = true), Playback.subtitleMode(false, inTheater = false, refused = false))
    }

    /** regression: every 2xxx error waited for the Mac, so a 401 or 404 retried for ever and never said why. */
    @Test fun `regression - the server's refusal is an error, not a lost connection`() {
        assertFalse(Playback.connectionLost(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(Playback.connectionLost(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertFalse(Playback.connectionLost(PlaybackException.ERROR_CODE_IO_NO_PERMISSION))
        assertTrue(Playback.connectionLost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(Playback.connectionLost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
    }
}
