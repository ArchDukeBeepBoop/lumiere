package app.lumiere.android

import android.view.KeyEvent.*
import app.lumiere.android.player.TvRemote
import app.lumiere.android.player.TvRemote.Act
import app.lumiere.android.player.TvRemote.At
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The TV player's remote, row by row. */
class TvRemoteTest {
    private val clean = At(visible = false, zone = -1, scrubbing = false, buttons = 4)
    private val bar = clean.copy(visible = true)
    private val buttons = bar.copy(zone = 1)
    private val scrub = bar.copy(scrubbing = true)

    @Test fun okPausesFromCleanTogglesOnTheBarPressesAButtonCommitsAScrub() {
        assertEquals(Act.PauseAndShow, TvRemote.down(KEYCODE_DPAD_CENTER, 0, clean))
        assertEquals(Act.Toggle, TvRemote.down(KEYCODE_DPAD_CENTER, 0, bar))
        assertEquals(Act.Press(1), TvRemote.down(KEYCODE_DPAD_CENTER, 0, buttons))
        assertEquals(Act.Commit, TvRemote.down(KEYCODE_DPAD_CENTER, 0, scrub))
    }

    @Test fun leftAndRightMeanTimeUnlessOnTheButtons() {
        assertEquals(Act.Skip(10), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, clean))
        assertEquals(Act.Skip(-10), TvRemote.down(KEYCODE_DPAD_LEFT, 0, clean))
        assertEquals(Act.Scrub(true), TvRemote.down(KEYCODE_DPAD_RIGHT, 3, clean))
        assertEquals(Act.Scrub(false), TvRemote.down(KEYCODE_DPAD_LEFT, 0, bar))
        assertEquals(Act.Zone(2), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, buttons))
        assertEquals(Act.Zone(3), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, buttons.copy(zone = 3)))
    }

    @Test fun upReachesTheButtonsDownTheTabs() {
        assertEquals(Act.Show, TvRemote.down(KEYCODE_DPAD_UP, 0, clean))
        assertEquals(Act.Zone(0), TvRemote.down(KEYCODE_DPAD_UP, 0, bar))
        assertEquals(Act.Zone(-1), TvRemote.down(KEYCODE_DPAD_DOWN, 0, buttons))
        assertEquals(Act.Tabs, TvRemote.down(KEYCODE_DPAD_DOWN, 0, bar))
        assertEquals(Act.Nothing, TvRemote.down(KEYCODE_DPAD_DOWN, 0, scrub))
    }

    @Test fun aStrayBackNeverEndsTheFilm() {
        assertEquals(Act.Show, TvRemote.back(clean))
        assertEquals(Act.Leave, TvRemote.back(bar))
        assertEquals(Act.Zone(-1), TvRemote.back(buttons))
        assertEquals(Act.Cancel, TvRemote.back(scrub))
    }

    /** regression: Back while Skip Intro or Up Next was counting down left the film. */
    @Test fun `regression - Back turns down what is offered, and OK takes it`() {
        val offered = clean.copy(offered = true)
        assertEquals(Act.Take, TvRemote.down(KEYCODE_DPAD_CENTER, 0, offered))
        assertEquals(Act.TurnDown, TvRemote.back(offered))
        assertEquals("with the transport up as well", Act.TurnDown, TvRemote.back(bar.copy(offered = true)))
        assertEquals("OK is the transport's while it shows", Act.Toggle, TvRemote.down(KEYCODE_DPAD_CENTER, 0, bar.copy(offered = true)))
        assertEquals("a scrub comes first", Act.Cancel, TvRemote.back(scrub.copy(offered = true)))
        assertEquals("with the transport up, left and right are still the film's", Act.Scrub(true), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, bar.copy(offered = true)))
        assertEquals("in the Quest's theater too", Act.Skip(10), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, offered.copy(unseen = true)))
    }

    /** regression: Skip Intro counted down with no Cancel, and "keep watching" on the next episode's card was words that no button reached. */
    @Test fun `regression - an offer has a button for no, and the remote reaches it`() {
        val offered = clean.copy(offered = true)
        assertEquals(Act.Choose(no = true), TvRemote.down(KEYCODE_DPAD_RIGHT, 0, offered))
        assertEquals(Act.TurnDown, TvRemote.down(KEYCODE_DPAD_CENTER, 0, offered.copy(refusing = true)))
        assertEquals(Act.Choose(no = false), TvRemote.down(KEYCODE_DPAD_LEFT, 0, offered.copy(refusing = true)))
        assertEquals("a long press moves once", Act.Nothing, TvRemote.down(KEYCODE_DPAD_RIGHT, 1, offered))
        holds("player/Offers.kt", "is Skip -> \"Cancel\"; is Next -> \"Keep Watching\"", "Answer(film, offer.no,")
        // It waits while the remote is on no, and the next offer begins on yes.
        holds("player/Film.kt", "if (player.isPlaying && !refusing) counting = left - 1", "refusing = false\n        counting = secondsFor(")
    }

    /** regression: in the Quest's theater a second push of the stick began a scrub that nobody could see, and the film stood still. */
    @Test fun `regression - out of sight, left and right always skip`() {
        for (at in listOf(clean, bar)) for (repeat in listOf(0, 3))
            assertEquals(Act.Skip(-10), TvRemote.down(KEYCODE_DPAD_LEFT, repeat, at.copy(unseen = true)))
    }

    @Test fun scrubbingGathersPaceAndOtherKeysAreNotThePlayers() {
        assertEquals(listOf(10f, 30f, 60f), listOf(0, 6, 14).map(TvRemote::step))
        assertEquals(Act.Commit, TvRemote.down(KEYCODE_MEDIA_PLAY_PAUSE, 0, scrub))
        assertEquals(Act.Skip(30), TvRemote.down(KEYCODE_MEDIA_FAST_FORWARD, 0, bar))
        assertNull(TvRemote.down(KEYCODE_VOLUME_UP, 0, bar))
    }
}
