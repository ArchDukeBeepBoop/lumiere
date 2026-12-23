package app.lumiere.android

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity

/** The Quest's theater drives this window (OpenApp): the controllers' buttons arrive as a TV remote's keys, through the window's own [dispatch]. */
internal fun ComponentActivity.hostInTheRoom(state: AppState, dispatch: (KeyEvent) -> Boolean) {
    OpenApp.state = state
    OpenApp.press = { code ->
        runOnUiThread {
            val now = SystemClock.uptimeMillis()
            dispatch(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            dispatch(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        }
    }
}

/** The window is going: the theater stops driving it. */
internal fun leaveTheRoom(state: AppState) {
    if (OpenApp.state === state) { OpenApp.state = null; OpenApp.press = null }
}
