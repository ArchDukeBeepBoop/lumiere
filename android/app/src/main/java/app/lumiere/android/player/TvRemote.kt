package app.lumiere.android.player

import android.view.KeyEvent

/** The TV player's remote as a table: where the player is and which key went down give what happens. Pure, so every row is tested; [Transport] carries it out. */
internal object TvRemote {
    /**
     * Whether the transport shows, what of it the remote is on ([zone]: -1 the bar, else one of the [buttons]), and whether it is
     * [scrubbing]. [offered]: Skip Intro or Up Next is on the picture, and [refusing], the remote is on its no. [unseen]: the
     * Quest's theater, where the transport's window is out of sight and nothing shows a scrub.
     */
    data class At(val visible: Boolean, val zone: Int, val scrubbing: Boolean, val buttons: Int, val offered: Boolean = false, val refusing: Boolean = false, val unseen: Boolean = false)

    sealed interface Act {
        data object Show : Act
        data object PauseAndShow : Act
        data object Toggle : Act
        data object ToggleAndShow : Act
        data class Press(val button: Int) : Act
        data object Commit : Act
        data object Cancel : Act
        data class Scrub(val forward: Boolean) : Act
        data class Skip(val seconds: Int) : Act
        data class Zone(val zone: Int) : Act
        /** What is offered: taken, or turned down. */
        data object Take : Act
        data object TurnDown : Act
        /** From one of an offer's two buttons to the other. */
        data class Choose(val no: Boolean) : Act
        data object Leave : Act
        data object Tabs : Act
        data object Menu : Act
        data object Nothing : Act
    }

    /** Scrubbing gathers pace while a key is held: 10 s a step, then 30, then 60. */
    fun step(repeat: Int): Float = when { repeat < 6 -> 10f; repeat < 14 -> 30f; else -> 60f }

    /** A short Back, decided on its release. */
    fun back(at: At): Act = when {
        at.scrubbing -> Act.Cancel
        at.zone >= 0 -> Act.Zone(-1)
        at.offered -> Act.TurnDown
        // A stray Back never ends the film: with nothing showing, it shows the transport.
        !at.visible -> Act.Show
        else -> Act.Leave
    }

    /** A key going down. Null: not the player's key. */
    fun down(code: Int, repeat: Int, at: At): Act? = when (code) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> when {
            repeat > 0 -> Act.Nothing
            at.scrubbing -> Act.Commit
            !at.visible -> if (!at.offered) Act.PauseAndShow else if (at.refusing) Act.TurnDown else Act.Take
            at.zone >= 0 -> Act.Press(at.zone)
            else -> Act.Toggle
        }
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> when {
            repeat > 0 -> Act.Nothing
            at.scrubbing -> Act.Commit
            else -> Act.ToggleAndShow
        }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            val forward = code == KeyEvent.KEYCODE_DPAD_RIGHT
            when {
                at.zone >= 0 -> Act.Zone((at.zone + if (forward) 1 else -1).coerceIn(0, (at.buttons - 1).coerceAtLeast(0)))
                // Held, it goes no further: a button was being chosen, and not a place in the film.
                at.offered && !at.visible && !at.scrubbing && !at.unseen -> if (repeat > 0) Act.Nothing else Act.Choose(no = forward)
                !at.unseen && (at.scrubbing || at.visible || repeat > 0) -> Act.Scrub(forward)
                // A tap with nothing showing: ten seconds, marked beside the playhead.
                else -> Act.Skip(if (forward) 10 else -10)
            }
        }
        KeyEvent.KEYCODE_DPAD_UP -> when {
            at.scrubbing -> Act.Nothing
            !at.visible -> Act.Show
            at.zone < 0 -> Act.Zone(0)
            else -> Act.Nothing
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> when {
            at.scrubbing -> Act.Nothing
            !at.visible -> Act.Show
            at.zone >= 0 -> Act.Zone(-1)
            else -> Act.Tabs
        }
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> Act.Menu
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> Act.Skip(30)
        KeyEvent.KEYCODE_MEDIA_REWIND -> Act.Skip(-30)
        else -> null
    }
}
