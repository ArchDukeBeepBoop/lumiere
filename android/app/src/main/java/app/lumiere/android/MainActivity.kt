package app.lumiere.android

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SoundEffectConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.lifecycleScope
import app.lumiere.android.api.SnapshotCache
import app.lumiere.android.local.LocalFiles
import app.lumiere.android.local.play
import app.lumiere.android.player.PictureInPicture
import app.lumiere.android.ui.Idle
import app.lumiere.android.ui.LumiereTheme
import kotlinx.coroutines.launch

/** The app's window. On the Quest it is the lobby, and [TheaterWindow][inRoom] is a second one that only plays the film. */
open class MainActivity : ComponentActivity(), Front.Watcher {
    private lateinit var state: AppState
    private lateinit var keys: RemoteKeys

    /** The film's host inside the Quest's theater (TheaterWindow), rather than the window in the lobby. */
    protected open val inRoom: Boolean get() = false

    /** Plays [p] here, from Home, once signed in: the theater's window starting the film it was opened for. */
    protected fun play(p: Screen.Player) {
        if (!::state.isInitialized || state.session == null) return
        state.tab(Screen.Home)
        state.push(p)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!inRoom) {
            CrashGuard.starting(this)
            // Two starts in a row that never drew: the safe screen, from which a fix can still be installed.
            if (CrashGuard.needsSafeMode(this)) { CrashGuard.showSafeMode(this); return }
        }
        Device.detect(this)
        Diagnostics.watch(this)
        SnapshotCache.dir = cacheDir.resolve("home")
        state = AppState(this, lifecycleScope)
        keys = RemoteKeys(state) { window.decorView.playSoundEffect(SoundEffectConstants.CLICK) }
        if (inRoom) hostInTheRoom(state) { dispatchKeyEvent(it) } else {
            Front.app.watcher = this
            // In the Quest's lobby a film plays in the theater round you, which hands back to this window after.
            if (Flavor.quest) state.playElsewhere = ::playInTheater
        }
        // Closed by the system to free memory, and now back: the title that was open, not the one it was first opened for.
        if (savedInstanceState == null) openFrom(intent) else if (!inRoom) restoreLast()
        setContent {
            LumiereTheme {
                // "tv" in the launch intent draws the TV's app on a phone held sideways, at a 1080p TV's scale (540
                // units tall): how its screens are checked without the TV.
                val preview = Flavor.tv && intent?.getBooleanExtra("tv", false) == true
                if (preview) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                val real = LocalDensity.current
                val text = real.fontScale * (1f + 0.15f * state.settings.textScale) * (if (Flavor.quest) QUEST_TEXT else 1f)
                val screen = resources.displayMetrics
                val density = Density(if (preview) minOf(screen.heightPixels, screen.widthPixels) / 540f else real.density, text)
                CompositionLocalProvider(LocalDensity provides density) {
                    App(state, theater = inRoom) { OpenApp.quit?.invoke() ?: finish() }
                }
            }
        }
    }

    private fun playInTheater(p: Screen.Player): Boolean = runCatching {
        startActivity(Intent().setClassName(this, "app.lumiere.android.spatial.LumiereSpace")
            .putExtra("play", p.id).putExtra("start", p.startSeconds ?: -1.0))
    }.onFailure { Log.w("Lumiere", "theater", it) }.isSuccess

    override fun onStart() {
        super.onStart()
        if (!::state.isInitialized || inRoom) return
        Front.app.enter(this)
        state.followLibrary()
        homeFromTheater()
    }

    override fun onStop() {
        super.onStop()
        if (!::state.isInitialized || inRoom) return
        state.cacheSync.stop()
        rememberLast()
        Front.app.leave(this)
    }

    /**
     * Leaving the app shuts the private room after the minutes Settings gives, at once by default, as quitting the Mac
     * app does, and stops music that came from it.
     */
    override fun appLeft() {
        state.pinOpen = false
        state.confirmExit = false
        if (!state.roomOpen) return
        if (state.settings.roomLockMinutes == 0) shutRoom() else state.leftAt = System.currentTimeMillis()
    }

    override fun appBack() {
        val left = state.leftAt ?: return
        state.leftAt = null
        val minutes = state.settings.roomLockMinutes
        if (state.roomOpen && minutes >= 0 && System.currentTimeMillis() - left >= minutes * 60_000L) shutRoom()
    }

    private fun shutRoom() {
        state.closeRoom()
        state.tab(Screen.Home)
    }

    override fun onResume() {
        super.onResume()
        if (::state.isInitialized) homeFromTheater()
    }

    /** Home pressed on the Quest's film bar: the lobby's window, which the theater hands back to, goes Home. */
    private fun homeFromTheater() {
        if (!Flavor.quest || inRoom) return
        if (!OpenApp.homeDue(OpenApp.homeAsked, SystemClock.elapsedRealtime())) return
        OpenApp.homeAsked = 0L
        state.tab(Screen.Home)
    }

    private fun rememberLast() {
        val id = when (val top = state.top) {
            is Screen.Player -> top.id.takeIf { top.own.isEmpty() }
            is Screen.Detail -> top.id
            else -> null
        }
        getSharedPreferences("lumiere", MODE_PRIVATE).edit()
            .putString("lastTitle", if (state.roomOpen) null else id)
            .putLong("lastTitleAt", System.currentTimeMillis()).apply()
    }

    private fun restoreLast() {
        val prefs = getSharedPreferences("lumiere", MODE_PRIVATE)
        val id = prefs.getString("lastTitle", null) ?: return
        if (System.currentTimeMillis() - prefs.getLong("lastTitleAt", 0) > 3 * 3600_000L) return
        if (state.session == null || state.stack.size > 1) return
        state.push(Screen.Detail(id))
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (::keys.isInitialized && keys.take(event)) || super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        Idle.poke()
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        if (::state.isInitialized) leaveTheRoom(state)
        if (Front.app.watcher === this) Front.app.watcher = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::state.isInitialized) return
        // Opened from the home screen while a TV-layout preview was up: back to the phone's own layout.
        if (this.intent?.getBooleanExtra("tv", false) == true && !intent.getBooleanExtra("tv", false)) {
            setIntent(intent)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            recreate()
            return
        }
        openFrom(intent)
    }

    /** A title from the widget or the TV's Play Next row, or a file another app opens with Lumiere. */
    private fun openFrom(intent: Intent?) {
        if (state.session == null) return
        LocalFiles.fromIntent(this, intent)?.let { state.play(it); return }
        val id = intent?.getStringExtra("item") ?: intent?.data?.getQueryParameter("item") ?: return
        state.tab(Screen.Home)
        val plays = intent?.getBooleanExtra("plays", false) == true
        state.scope.launch { state.openFromOutside(id) { if (plays) Screen.Player(id, null) else Screen.Detail(id) } }
    }

    /** Leaving mid-film keeps it going in a small window, on a phone. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!::state.isInitialized) return
        if (Flavor.phone && PictureInPicture.player?.isPlaying == true && !state.roomOpen) PictureInPicture.enter(this)
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        if (::state.isInitialized) PictureInPicture.inPip = inPip
    }

    @Deprecated("Only for opening the private room where Android is older than 10")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (::state.isInitialized && requestCode == Room.CONFIRM_REQUEST) Room.confirmed(resultCode == RESULT_OK)
    }

    companion object {
        /** Opens [title]'s page, or Home without one, or [plays] it from where it was left: what the widgets and the TV's Play Next row start. */
        fun opening(context: Context, title: String?, plays: Boolean = false): Intent = Intent(context, MainActivity::class.java).setAction("app.lumiere.android.OPEN_ITEM")
            .apply { title?.let { putExtra("item", it).putExtra("plays", plays) } }
    }
}

/** How much larger text is in the Quest's window than on the TV: Meta asks for 14 sp at the least, and the TV's smallest is under 12. */
internal const val QUEST_TEXT = 1.2f
