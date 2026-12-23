package app.lumiere.android.spatial

import android.os.Bundle
import app.lumiere.android.MainActivity
import app.lumiere.android.OpenApp

/** The film's host inside the theater: the app's own window, embedded in a hidden panel, playing the film the theater was opened for. Browsing stays in the lobby. */
class TheaterWindow : MainActivity() {
    override val inRoom: Boolean get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OpenApp.pendingPlay?.let { play(it); OpenApp.pendingPlay = null }
    }
}
