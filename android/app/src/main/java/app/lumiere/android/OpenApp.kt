package app.lumiere.android

/**
 * The window a film plays in, for the Quest's theater that hosts it (LumiereSpace): the theater presses its keys and
 * is what quits. Unset on the phone and TV, where every caller falls back to the activity's own way.
 */
object OpenApp {
    /** The open window's state, while it is open. */
    @Volatile var state: AppState? = null
    /** Closes the theater, of which this window is only a panel. */
    @Volatile var quit: (() -> Unit)? = null
    /** Presses a remote key in the window, as a TV remote would. */
    @Volatile var press: ((Int) -> Unit)? = null
    /** The film the theater was opened for, until its window starts it. */
    @Volatile var pendingPlay: Screen.Player? = null

    /** When Home was pressed on the film's bar (elapsedRealtime, 0 for not). The lobby goes Home as the theater hands back to it. */
    @Volatile var homeAsked = 0L

    /** How long after Home was pressed the lobby still takes it. */
    const val HOME_FRESH_MS = 60_000L

    fun homeDue(asked: Long, now: Long): Boolean = asked > 0L && now >= asked && now - asked <= HOME_FRESH_MS
}
