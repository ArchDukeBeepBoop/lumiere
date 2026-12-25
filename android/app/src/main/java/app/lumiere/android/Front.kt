package app.lumiere.android

/**
 * Which of the app's windows are on screen. The Quest's lobby stops as a film opens the theater, which is not leaving
 * the app: the private room's lock counts from when no window is left.
 */
class Front {
    /** Told when the app is left and when it is back. */
    interface Watcher {
        fun appLeft()
        fun appBack()
    }

    var watcher: Watcher? = null
    private val shown = mutableSetOf<Any>()
    private var away = false

    fun enter(window: Any) {
        shown += window
        if (away) { away = false; watcher?.appBack() }
    }

    /** The headset was taken off a private film: that is leaving, though a window is still up. */
    fun takenOff() {
        if (!away) { away = true; watcher?.appLeft() }
    }

    fun leave(window: Any) {
        if (shown.remove(window) && shown.isEmpty() && !away) { away = true; watcher?.appLeft() }
    }

    companion object { val app = Front() }
}
