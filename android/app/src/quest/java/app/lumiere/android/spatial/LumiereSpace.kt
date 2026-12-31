package app.lumiere.android.spatial

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import app.lumiere.android.Front
import app.lumiere.android.OpenApp
import app.lumiere.android.R
import app.lumiere.android.Screen
import app.lumiere.android.player.Theater
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.compose.ComposeViewPanelRegistration
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.isdk.IsdkSystem
import com.meta.spatial.mruk.MRUKFeature
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.ActivityPanelRegistration
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.MicrogesturesSystem
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.PanelSettings
import com.meta.spatial.toolkit.PanelStyleOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.SceneObjectSystem
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.VideoSurfacePanelRegistration
import com.meta.spatial.toolkit.Visible
import com.meta.spatial.toolkit.createPanelEntity
import com.meta.spatial.vr.HandMicrogestureLocomotionSystem
import com.meta.spatial.vr.LocomotionSystem
import com.meta.spatial.vr.VRFeature
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The theater: what Play in the lobby's window opens on a Quest. The film plays on a screen of its own round you
 * (TheaterStage), hosted by a window that stays hidden but for the player's questions (TheaterWindow). When the
 * player goes, however it goes, the theater closes and the lobby is where you left it.
 */
class LumiereSpace : AppSystemActivity() {
    private val scope = MainScope()
    private var window: Entity? = null
    private var theater: TheaterStage? = null
    private var mruk: MRUKFeature? = null
    private var walls: RoomWalls? = null
    /** The player has been up: the theater closes once it's gone. */
    private var played = false
    private var opened = 0L
    private var inFront = false
    private val still = Stillness { Log.i("Lumiere", it) }

    override fun registerFeatures(): List<SpatialFeature> {
        val features = mutableListOf<SpatialFeature>(VRFeature(this), ComposeFeature())
        runCatching { MRUKFeature(this, systemManager) }
            .onSuccess { mruk = it; features += it }
            .onFailure { Log.w("Lumiere", "no room understanding: the screen can only be pinned in the air", it) }
        return features
    }

    @Deprecated("The headset asks for the spatial data permission the platform way.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RoomWalls.REQUEST) walls?.answered(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        latest = this
        OpenApp.pendingPlay = film(intent)
        super.onCreate(savedInstanceState)
        opened = SystemClock.elapsedRealtime()
        OpenApp.quit = { runOnUiThread { finishAndRemoveTask() } }
        Theater.enabled = true
        systemManager.registerSystem(Remote())
    }

    /** Play pressed again in the lobby while the theater is still up: that film now. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        film(intent)?.let { p -> OpenApp.state?.let { it.tab(Screen.Home); it.push(p) } ?: run { OpenApp.pendingPlay = p } }
    }

    private fun film(i: Intent?): Screen.Player? {
        val id = i?.getStringExtra("play") ?: return null
        return Screen.Player(id, i.getDoubleExtra("start", -1.0).takeIf { it >= 0 })
    }

    private fun panel(id: Int, content: @Composable () -> Unit, settings: () -> PanelSettings) = ComposeViewPanelRegistration(
        id,
        composeViewCreator = { _, context -> ComposeView(context).apply { setContent { content() } } },
        settingsCreator = { settings() },
    )

    private fun clear(widthM: Float, heightM: Float, widthDp: Float, heightDp: Float) = UIPanelSettings(
        shape = QuadShapeOptions(width = widthM, height = heightM),
        display = DpDisplayOptions(width = widthDp, height = heightDp),
        style = PanelStyleOptions(themeResourceId = R.style.LumiereClearPanel),
    )

    override fun registerPanels(): List<PanelRegistration> = listOf(
        ActivityPanelRegistration(R.id.lumiere_window, classIdCreator = { TheaterWindow::class.java }, settingsCreator = {
            UIPanelSettings(
                shape = QuadShapeOptions(width = Window.WIDTH_M, height = Window.HEIGHT_M),
                display = DpDisplayOptions(width = Window.WIDTH_DP.toFloat(), height = Window.HEIGHT_DP.toFloat()),
            )
        }),
        // A video layer the headset draws directly, made for each film at its shape.
        VideoSurfacePanelRegistration(
            R.id.lumiere_screen,
            surfaceConsumer = { _, surface -> Handler(mainLooper).post { Theater.surface = surface } },
            settingsCreator = { _ -> TheaterPanels.screenSettings() },
        ),
        panel(R.id.lumiere_captions, { TheaterCaptions() }) { TheaterPanels.captionSettings() },
        panel(R.id.lumiere_bar, { FilmBar.Panel() }) { TheaterPanels.barSettings() },
        panel(R.id.lumiere_menu, { BarMenu.Panel() }) { clear(BarMenu.WIDTH_M, BarMenu.HEIGHT_M, BarMenu.WIDTH_DP, BarMenu.HEIGHT_DP) },
        panel(R.id.lumiere_places, { PlacePicker.Panel() }) { clear(PlacePicker.WIDTH_M, PlacePicker.HEIGHT_M, PlacePicker.WIDTH_DP, PlacePicker.HEIGHT_DP) },
        panel(R.id.lumiere_glow, { ScreenGlow.Panel() }) { (TheaterStage.current ?: TheaterGeometry.room(1920, 1080)).let { ScreenGlow.settings(it.widthM, it.heightM) } },
        panel(R.id.lumiere_pause, { PauseCard.Panel() }) { clear(PauseCard.WIDTH_M, PauseCard.HEIGHT_M, PauseCard.WIDTH_DP, PauseCard.HEIGHT_DP) },
    )

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        scene.enablePassthrough(true)
        scene.setLightingEnvironment(ambientColor = Vector3(0.6f), sunColor = Vector3(0f), sunDirection = -Vector3(1f, 3f, 2f))
        window = Entity.createPanelEntity(R.id.lumiere_window,
            Transform(Pose(Vector3(0f, Window.HEIGHT_ABOVE_FLOOR_M - TheaterStage.MENU_BELOW_M, TheaterStage.MENU_M))),
            Scale(Vector3(TheaterStage.MENU_SCALE)), Visible(false))
        settle()
        followHands()
        walls = mruk?.let { RoomWalls(this, it) }
        val sky = Sky { e -> systemManager.findSystem<SceneObjectSystem>().getSceneObject(e) }
        theater = TheaterStage(scene, ScreenPlace(this), sky, walls, Fingers(this)) { window }
        systemManager.registerSystem(EachFrame { theater?.eachFrame() })
        readSettings()
        scope.launch {
            // The headset's session ends before this activity does.
            while (!isFinishing) {
                runCatching { theater?.tick() }.onFailure { Log.w("Lumiere", "theater", it) }
                runCatching { watchForStillness() }.onFailure { Log.w("Lumiere", "stillness", it) }
                closeWhenDone()
                delay(TICK_MS)
            }
        }
    }

    /**
     * The thumbsticks and the hands' own turning move you about by default; here they're the remote's. The locomotion
     * system is turned off, never removed: input reads it every frame, and without it the app stopped at launch.
     */
    private fun settle() {
        runCatching { systemManager.findSystem<LocomotionSystem>().enableLocomotion(false) }
            .onFailure { Log.w("Lumiere", "locomotion left on", it) }
        runCatching { systemManager.findSystem<HandMicrogestureLocomotionSystem>().enableHandLocomotion(false) }
            .onFailure { Log.w("Lumiere", "hand turning left on", it) }
    }

    /** A thumb's taps and swipes as the remote (Gestures), and each hand's presses and grabs (Hands). */
    private fun followHands() {
        runCatching {
            val gestures = systemManager.tryFindSystem<MicrogesturesSystem>() ?: MicrogesturesSystem().also { systemManager.registerSystem(it) }
            // The SDK's own frame loop: a failure inside would stop the app.
            gestures.addListener { gesture, _ -> runCatching { thumb(gesture) }.onFailure { Log.w("Lumiere", "gesture", it) } }
        }.onFailure { Log.w("Lumiere", "no hand gestures", it) }
        runCatching {
            Hands.watch(systemManager.findSystem<IsdkSystem>()) { id -> runCatching { resources.getResourceEntryName(id) }.getOrDefault("panel $id") }
        }.onFailure { Log.w("Lumiere", "hands not told", it) }
    }

    private fun thumb(gesture: Int) {
        val asking = Theater.chromeUp
        val reaches = Gestures.delivers(FilmBar.isUp, asking, Press.carrying)
        FilmBar.wake()
        if (reaches) Gestures.keysFor(gesture, asking).forEach(Remote::deliver)
    }

    /** Settings › Headset, read each time they're needed. These outlive the theater, so they hold the settings and never the activity. */
    private fun readSettings() {
        val headset = getSharedPreferences("lumiere.prefs", MODE_PRIVATE)
        val app = applicationContext
        Sounds.enabled = { headset.getBoolean("questTouchSounds", true) }
        FilmLight.enabled = { headset.getBoolean("questFilmLight", true) }
        Lights.enabled = { headset.getBoolean("questLightsOnPause", true) }
        ScreenGlow.enabled = { headset.getBoolean("questScreenGlow", true) }
        PauseCard.twentyFour = { DateFormat.is24HourFormat(app) }
        Sounds.prepare(this)
    }

    /** Back to the lobby once the player has gone, or if it never came. */
    private fun closeWhenDone() {
        val playing = OpenApp.state?.top is Screen.Player
        if (playing) played = true
        val gone = played && !playing
        val never = !played && SystemClock.elapsedRealtime() - opened > NEVER_STARTED_MS
        if (gone || never) { played = false; opened = Long.MAX_VALUE; finishAndRemoveTask() }
    }

    /** Not every headset tells: a Quest 3S has no sensor for being worn, so it is also taken off once it lies still (Stillness). */
    override fun onHMDUnmounted() {
        super.onHMDUnmounted()
        closePrivate("taken off")
    }

    override fun onResume() { super.onResume(); inFront = true }
    override fun onPause() { inFront = false; still.reset(); super.onPause() }

    /** Watched only while the theater is in front: behind another app the view stands still by itself. */
    private fun watchForStillness() {
        if (!inFront || !Theater.isPrivate()) { still.reset(); return }
        val head = scene.getViewerPose()
        if (still.lies(head.t, head.q * Vector3(0f, 1f, 0f), SystemClock.elapsedRealtime())) closePrivate("lying still")
    }

    /** Whoever wears the headset next is not shown a private film, nor the room it came from. Its place is kept, as on leaving any film. */
    private fun closePrivate(why: String) {
        val closes = getSharedPreferences("lumiere.prefs", MODE_PRIVATE).getBoolean("questClosesPrivate", true)
        if (!closes || !Theater.isPrivate()) return
        Log.i("Lumiere", "$why: closing")
        Front.app.takenOff()
        Theater.leave?.invoke() ?: finishAndRemoveTask()
    }

    /** The headset's own Reset View. */
    override fun onRecenter(isUserInitiated: Boolean) {
        super.onRecenter(isUserInitiated)
        scope.launch {
            // Your head's place in the room is only right a moment after.
            delay(RECENTRED_MS)
            runCatching { theater?.resetView() }.onFailure { Log.w("Lumiere", "recenter", it) }
        }
    }

    // One of the app's windows (Front): the lobby stops as this opens, which is not leaving the app.
    override fun onStart() { super.onStart(); Front.app.enter(this) }
    override fun onStop() {
        if (!getSystemService(PowerManager::class.java).isInteractive) closePrivate("asleep")
        Front.app.leave(this)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        // Android may destroy this one after the next film's theater is up: what's shared is then that one's.
        if (isFinishing && latest === this) {
            latest = null
            OpenApp.quit = null
            Theater.enabled = false
            theater?.close()
            Sounds.release()
        }
        super.onDestroy()
    }

    companion object {
        private const val TICK_MS = 100L
        private const val RECENTRED_MS = 250L
        /** How long the film has to start before the theater gives up. */
        const val NEVER_STARTED_MS = 30_000L
        /** The theater now up. */
        private var latest: LumiereSpace? = null
    }
}
