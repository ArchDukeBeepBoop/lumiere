package app.lumiere.android.spatial

import android.os.SystemClock
import android.util.Log
import app.lumiere.android.OpenApp
import app.lumiere.android.R
import app.lumiere.android.player.Entry
import app.lumiere.android.player.Theater
import app.lumiere.android.ui.Notice
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.SpatialSDKExperimentalAPI
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.Scene
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.TransformParent
import com.meta.spatial.toolkit.Visible
import com.meta.spatial.toolkit.createPanelEntity
import kotlin.math.atan2

/**
 * The theater round you: a film's screen in the place you chose, on your wall, or floating before you, with its
 * captions under it and its bar low before you (FilmBar). The film's host window shows only for a question the
 * player asks. What a hand carries (Carry) stays where it was put until Reset View.
 */
class TheaterStage(
    private val scene: Scene,
    private val place: ScreenPlace,
    private val sky: Sky,
    private val walls: RoomWalls?,
    fingers: Fingers,
    private val window: () -> Entity?,
) {
    private var screen: Entity? = null
    private var captions: Entity? = null
    private var glow: Entity? = null
    private var bar: Entity? = null
    private var made: Theater.Request? = null
    private var windowShown = true
    private var barShown = true
    /** The screen is made again at the next tick: a new size or place, a wall just read. */
    private var remake = false

    /** What opens over the bar is laid out from the bar's own frame, so it opens wherever the bar was carried. */
    private val pops = StagePops(scene) { s -> barFrame?.let { f -> f.at(s.moved(place.moved(HandReach.now))).let { at -> Pose(at, Grasp.facing(at, f.eye)) } } }
    private val follow = HeadFollow()
    private val carry = Carry(scene, fingers)
    /** Where the bar was laid out from, and its scale. */
    private var barFrame: HandReach.Frame? = null
    private var barScale = 1f
    /** A floating screen: where it was laid out from, where it starts, and where a hand put it in this place. */
    private var screenFrame: HandReach.Frame? = null
    private var screenSpot: HandReach.Spot? = null
    private var screenMoved: Pair<Place, HandReach.Nudge>? = null
    private var screenCarried = false

    private val tvModeOn: Pair<String, () -> Unit> = "TV Mode" to ::hang
    private val tvModeOff: Pair<String, () -> Unit> = "Leave TV Mode" to { place.mount = null; remake = true; say("The screen floats again") }

    init {
        Theater.menu = ::menu
        PlacePicker.current = { place.where }
        PlacePicker.onPick = { if (it != place.where) screenMoved = null; place.where = it; remake = true }
        FilmBar.resetView = ::resetView
        carry.parts = ::carriable
        carry.members = { g -> if (g == Carry.Group.SCREEN) listOfNotNull(screen.takeIf { screenCarried }) else listOfNotNull(bar) + pops.open() }
        carry.setDown = ::setDown
        // Read while the film loads: in TV Mode there is no screen until its wall is known.
        if (place.mountHere?.wall != null) readWalls()
    }

    /** The theater is closing. The lobby shares its process, so nothing that outlives this stage may keep hold of it. */
    fun close() {
        Theater.menu = null
        Theater.barButton = null
        PlacePicker.close()
        FilmBar.close()
        BarMenu.close()
    }

    /** Every frame, not on [tick]: the picture round you moves with your head each frame, and its screen with it. */
    fun eachFrame() {
        follow.tick(screen, scene.getViewerPose().t)
        carry.frame()
    }

    /** What a whole hand can take hold of now. A faded bar isn't among it: it would be moved unseen. */
    private fun carriable(): List<Carry.Part> = buildList {
        val spec = current
        screen?.takeIf { screenCarried && spec != null }?.let { add(Carry.Part(it, spec!!.widthM, spec.heightM, Carry.Group.SCREEN)) }
        bar?.takeIf { barShown && FilmBar.isUp }?.let { add(Carry.Part(it, FilmBar.WIDTH_M * barScale, FilmBar.WIDTH_M / FilmBar.ASPECT * barScale, Carry.Group.CONTROLS)) }
        addAll(pops.parts())
    }

    /** The controls keep where they were put on the headset; a screen, only while it stays in this place. */
    private fun setDown(group: Carry.Group) {
        if (group == Carry.Group.CONTROLS) {
            val f = barFrame ?: return
            val b = bar ?: return
            val n = HandReach.Nudge.between(HandReach.bar(HandReach.now), f.spotOf(b.getComponent<Transform>().transform.t))
            place.setMoved(HandReach.now, n)
            Log.i("Lumiere", "hands: the controls kept ${"%.2f".format(n.rightM)} m right, ${"%.2f".format(n.upM)} m up, ${"%.2f".format(-n.aheadM)} m nearer than they start")
        } else {
            val f = screenFrame ?: return
            val from = screenSpot ?: return
            val s = screen ?: return
            screenMoved = place.where to HandReach.Nudge.between(from, f.spotOf(s.getComponent<Transform>().transform.t))
        }
    }

    /** What was carried goes back where it starts, and the screen and bar come back before you (a screen on your wall, to its wall). */
    fun resetView() {
        if (made == null) return
        place.setMoved(HandReach.Mode.TOUCH, HandReach.Nudge())
        place.setMoved(HandReach.Mode.RAY, HandReach.Nudge())
        screenMoved = null
        remake = true
    }

    fun tick() {
        watchForReset()
        reach()
        val request = Theater.request
        if (request != made || (remake && request != null)) {
            remake = false
            val sameFilm = made != null && request != null
            clearScreen()
            // Where to Watch belongs to a film: it never outlives one, or opens over a new one.
            if (!sameFilm) PlacePicker.open = false
            if (request == null) BarMenu.close() else make(request, placeWindow = !sameFilm)
        }
        showWindow(Theater.chromeUp)
        pops.tick()
        lights()
        // Your wall belongs to your own room. The same two pairs each time: a new one redraws the bar.
        Theater.barButton = if (place.where != Place.ROOM) null else if (place.mount == null) tvModeOn else tvModeOff
    }

    private fun make(request: Theater.Request, placeWindow: Boolean) {
        val head = scene.getViewerPose()
        val ahead = level(head.forward())
        Recline.now = Recline.degrees(place.recline)
        // The title's own choice in the 3D menu, else worked out from its name and shape.
        val format = place.formatFor(request.itemId) ?: StereoDetect.of(request.name, request.width, request.height)
        currentFormat = format
        if (format.sphere) surround(request, head.t, ahead) else if (!stand(request, format, head.t, ahead)) return
        made = request
        if (!format.sphere && place.where.stereo) screen?.let { follow.start(it.getComponent<Transform>().transform, head.t) }
        Log.i("Lumiere", "theater: screen for ${request.width}x${request.height} ${format.name} in ${place.where.name}" +
            " mount=${place.mountHere?.let { if (it.wall != null) "wall" else "pinned" } ?: "none"} head=${head.t} screen=${screen?.getComponent<Transform>()?.transform?.t}")
        FilmBar.title = request.name
        FilmBar.screen = screenControls(place, format.sphere) { remake = true }
        val (barPose, barSize) = barAt(head.t, ahead)
        bar = Entity.createPanelEntity(R.id.lumiere_bar, barPose, barSize)
        barShown = true
        FilmBar.wake()
        if (!placeWindow) return
        // The film's host window waits out of sight just above the bar, where a question will show.
        val w = window() ?: return
        val at = Recline.at(head.t, ahead, MENU_M, -MENU_BELOW_M)
        w.setComponent(Transform(Pose(at, Quaternion.fromDirection((at - head.t).normalize()))))
        w.setComponent(Scale(Vector3(MENU_SCALE)))
        w.setComponent(Visible(false))
        windowShown = false
    }

    /** 180° and 360°: the picture is the world, so there's no place and no room behind it. */
    private fun surround(request: Theater.Request, eye: Vector3, ahead: Vector3) {
        val facing = Recline.facingTurn(ahead)
        current = TheaterGeometry.sized(1f, request.width, request.height, TheaterGeometry.SPHERE_RADIUS_M)
            .copy(pixelWidth = request.width.coerceIn(1, 8192), pixelHeight = request.height.coerceIn(1, 8192))
        runCatching { sky.clear() }
        runCatching { scene.enablePassthrough(false) }
        screen = Entity.createPanelEntity(R.id.lumiere_screen, Transform(Pose(eye, facing)))
        captions = Entity.createPanelEntity(R.id.lumiere_captions,
            Transform(Pose(Recline.at(eye, ahead, SPHERE_CAPTIONS_M, -SPHERE_CAPTIONS_BELOW_M), facing)))
    }

    /** A flat or 3D film's screen, in its place. False while your walls are still being read: it's made when they arrive. */
    private fun stand(request: Theater.Request, format: StereoDetect.Format, eye: Vector3, ahead: Vector3): Boolean {
        // One eye's picture sets the screen's shape; the layer takes the whole frame, both eyes.
        val eyeWidth = (request.height * StereoDetect.eyeAspect(format, request.width, request.height)).toInt()
        val (shape, pose) = placed(request.copy(width = eyeWidth), eye, ahead) ?: return false
        val spec = shape.copy(pixelWidth = request.width.coerceIn(1, 8192), pixelHeight = request.height.coerceIn(1, 8192))
        current = spec
        val where = place.where
        skyYaw = atan2(ahead.x, ahead.z)
        lit = false; filmTint = null; ScreenGlow.lit = false
        val picture = where.pictureFor(film = true, place.seat)
        sky.tip = Recline.now
        sky.stereo = where.stereo
        runCatching { sky.show(picture?.first, skyYaw, picture?.second ?: 1f) }.onFailure { Log.w("Lumiere", "sky", it) }
        lightFrom(request.itemId)
        runCatching { scene.enablePassthrough(where.passthrough) }
        screenCarried = HandReach.grabbable(where, mounted = place.mountHere != null)
        screen = Entity.createPanelEntity(R.id.lumiere_screen, Transform(pose)).also { s ->
            // Under the screen's foot, a little in front of it: you are toward -Z in its frame.
            val c = TheaterGeometry.captions(spec)
            captions = Entity.createPanelEntity(R.id.lumiere_captions, Transform(Pose(Vector3(0f, -c.belowMiddleM, -0.02f))), TransformParent(s))
            if (ScreenGlow.enabled()) glow = Entity.createPanelEntity(R.id.lumiere_glow, Transform(Pose(Vector3(0f, 0f, ScreenGlow.BEHIND_M))), TransformParent(s))
        }
        return true
    }

    /** The bar's place and size for how you reach now, before your eyes at [eye]: where it starts, or where it was carried. */
    private fun barAt(eye: Vector3, ahead: Vector3): Pair<Transform, Scale> {
        val f = HandReach.Frame(eye, ahead, Recline.now)
        val s = HandReach.bar(HandReach.now).moved(place.moved(HandReach.now))
        barFrame = f; barScale = s.scale
        val at = f.at(s)
        return Transform(Pose(at, Grasp.facing(at, eye))) to Scale(Vector3(s.scale))
    }

    /**
     * The controls laid out for how you reach: within a fingertip's reach with hands alone, where a ray finds them
     * with a controller. Within reach the bar goes while something covers it, or it takes the fingertip meant for that.
     */
    private fun reach() {
        // Nothing is laid out again under a hand that's carrying it.
        if (carry.holding != null) return
        val mode = runCatching { Hands.sense() }.getOrNull()
        if (mode != null && mode != HandReach.now) {
            HandReach.now = mode
            Log.i("Lumiere", "hands: " + if (mode == HandReach.Mode.TOUCH) "hands alone, the controls within reach" else "a controller, the controls back where its ray finds them")
            bar?.let { b ->
                val head = scene.getViewerPose()
                val (pose, size) = barAt(head.t, level(head.forward()))
                b.setComponent(pose); b.setComponent(size)
            }
        }
        val b = bar ?: return
        val show = HandReach.barShown(HandReach.now, FilmBar.covered())
        if (show != barShown) { barShown = show; b.setComponent(Visible(show)) }
    }

    /** The screen's shape and place for [request]: in a place, on your wall, pinned, or floating. Null while your walls are being read. */
    private fun placed(request: Theater.Request, eye: Vector3, ahead: Vector3): Pair<TheaterGeometry.Spec, Pose>? {
        val where = place.where
        if (where != Place.ROOM) {
            val eyes = eyesApart()
            val spec = where.screen(request.width, request.height, place.size, eyes, place.seat).let { if (where.drawn == null) TheaterGeometry.seated(it, place.seat) else it }
            if (where.stereo) Log.i("Lumiere", "stage: eyes ${"%.1f".format(eyes * 1000)} mm apart, the screen on ${where.name}'s wall at ${"%.3f".format(spec.distanceM)} m")
            return spec to floating(eye, ahead, spec, HandReach.grabbable(where, mounted = false))
        }
        val m = place.mountHere
        if (m?.wall != null && walls != null) {
            if (walls.state != RoomWalls.State.READY) {
                // Asked once: a tick asks ten times a second while the room is read.
                if (walls.state != RoomWalls.State.LOADING) readWalls()
                return null
            }
            val wall = walls.wall(m.wall) ?: run { floatAgain("That wall is gone from Space Setup, so the screen floats"); return null }
            val aspect = request.width.toFloat() / request.height.coerceAtLeast(1)
            val distance = WallMount.distance(wall, eye)
            val holds = WallMount.widest(wall, aspect)
            val (width, cut) = TvMode.fitted(place.tvSize, holds)
            if (cut && place.tvSize != toldCut) {
                toldCut = place.tvSize
                say("This wall holds up to ${TvMode.largestFitting(holds)?.let { "$it″" } ?: "a smaller screen"}", "The screen is as large as the wall allows")
            }
            val spec = TheaterGeometry.sized(width, request.width, request.height, distance)
            val (x, y) = WallMount.fit(wall, m.x, m.y, spec.widthM, spec.heightM)
            return spec to WallMount.pose(wall, x, y, eye)
        }
        if (m != null) {
            val spec = TheaterGeometry.sized(TvMode.widthM(TvMode.INCHES[place.tvSize]), request.width, request.height, ScreenPlace.PIN_DISTANCE_M)
            return spec to ScreenPlace.pinnedPose(m)
        }
        val spec = TheaterGeometry.seated(TheaterGeometry.room(request.width, request.height, place.size), place.seat)
        return spec to floating(eye, ahead, spec, carried = true)
    }

    /** A screen before you: where it starts or, one a hand can carry, where the hand put it in this place, facing you. */
    private fun floating(eye: Vector3, ahead: Vector3, spec: TheaterGeometry.Spec, carried: Boolean): Pose {
        val f = HandReach.Frame(eye, ahead, Recline.now)
        val start = HandReach.Spot(spec.distanceM, spec.aboveEyesM)
        screenFrame = f; screenSpot = start
        val n = screenMoved?.takeIf { carried && it.first == place.where }?.second
            ?: return Pose(f.at(start), Recline.facingTurn(ahead))
        val at = f.at(start.moved(n))
        return Pose(at, Grasp.facing(at, eye))
    }

    /** How far apart your eyes are, as the headset has them; the pictures' own spacing should the call fail. */
    @OptIn(SpatialSDKExperimentalAPI::class)
    private fun eyesApart(): Float =
        runCatching { scene.getEyeOffsets().let { (left, right) -> Place.eyesApart(left, right) } }.getOrDefault(Place.PICTURE_EYES_M)

    private var skyYaw = 0f
    /** The place is lit now (the film paused a while); down again when it plays. */
    private var lit = false
    private var pausedSince = 0L
    /** The film's colour on the place's light, put back when the lights go down again. */
    private var filmTint: FilmLight.Rgb? = null
    /** The colour fetched and whose it is, so a new place or size doesn't fetch it again and flash white meanwhile. */
    private var filmColour: Pair<String, FilmLight.Rgb>? = null

    /** The place's light and the glow behind the screen take the film's colour, from its backdrop (FilmLight). */
    private fun lightFrom(itemId: String) {
        fun take(c: FilmLight.Rgb) {
            ScreenGlow.colour = c
            if (place.where.picture == null || !FilmLight.enabled()) return
            filmTint = c
            if (!lit) runCatching { sky.tint(c) }
        }
        filmColour?.takeIf { it.first == itemId }?.let { take(it.second); return }
        ScreenGlow.colour = null
        val server = OpenApp.state?.server ?: return
        if (itemId.isEmpty() || !(FilmLight.enabled() || ScreenGlow.enabled())) return
        FilmLight.fetch(server.http, server.imageUrl(itemId, "Backdrop", null, 64)) { c ->
            if (c == null) return@fetch
            filmColour = itemId to c
            if (made?.itemId == itemId) take(c)
        }
    }

    /** House lights (Lights): the place's lit picture once the film has been paused a moment, its dark one as it plays. */
    private fun lights() {
        if (made == null) return
        val player = Theater.player
        // Paused by you: buffering and seeking raise neither the lights nor the card.
        val pausedByYou = player != null && !player.playWhenReady
        val now = System.currentTimeMillis()
        if (!pausedByYou) pausedSince = 0L else if (pausedSince == 0L) pausedSince = now
        val pausedFor = if (pausedSince == 0L) 0L else now - pausedSince
        PauseCard.shown = PauseCard.wanted(pausedByYou, pausedFor, BarMenu.kind != null || PlacePicker.open || Theater.chromeUp)
        if (PauseCard.shown) Theater.clock?.let { c -> PauseCard.left = PauseCard.left((c.now() * 1000).toLong(), (c.duration() * 1000).toLong(), now, PauseCard.twentyFour()) }
        // In 180° and 360° the film is the world: no place to light.
        if (currentFormat.sphere) return
        val want = Lights.up(pausedByYou && Lights.enabled(), pausedFor)
        ScreenGlow.lit = want
        if (want == lit) return
        lit = want
        val picture = place.where.pictureFor(film = !want, place.seat) ?: return
        runCatching {
            sky.show(picture.first, skyYaw, picture.second)
            sky.tint(if (want) null else filmTint)
        }.onFailure { Log.w("Lumiere", "lights", it) }
    }

    /** The room's own rows in the player's More menu. */
    private fun menu(): List<Entry> {
        val request = Theater.request
        val id = request?.itemId.orEmpty()
        val chosen = place.formatFor(id)
        val guessed = request?.let { StereoDetect.of(it.name, it.width, it.height) } ?: StereoDetect.Format.FLAT
        return listOf(Entry.Link("3D", chosen?.label ?: "Auto (${guessed.label})") {
            listOf(Entry.Choice("Auto (${guessed.label})", chosen == null) { place.setFormat(id, null); remake = true }) +
                StereoDetect.Format.entries.map { f -> Entry.Choice(f.label, f == chosen) { place.setFormat(id, f); remake = true } }
        })
    }

    /** The screen onto the wall you look at, from Space Setup. With no wall to be had it's pinned where you look, and you're told why. */
    private fun hang() {
        fun pinHere(why: String) {
            val head = scene.getViewerPose()
            val ahead = level(head.forward())
            val at = head.t + ahead * ScreenPlace.PIN_DISTANCE_M
            place.mount = ScreenPlace.Mount(null, 0f, 0f, Vector3(at.x, head.t.y, at.z), atan2(ahead.x, ahead.z))
            remake = true
            say("Pinned where you're looking", why)
        }
        val w = walls ?: return pinHere("This headset's room data isn't available")
        say("Reading your room's walls…")
        w.load { state ->
            when (state) {
                RoomWalls.State.READY -> {
                    val head = scene.getViewerPose()
                    val hit = WallMount.facing(w.walls(), head.t, head.forward().normalize())
                    if (hit == null) pinHere(if (w.walls().isEmpty()) "Space Setup has no walls" else "None of your walls is in front of you")
                    else {
                        place.mount = ScreenPlace.Mount(hit.first.id, hit.second.first, hit.second.second)
                        remake = true
                        say("TV Mode", "On your wall at ${TvMode.NAMES[place.tvSize]}. Films in your room play here now.")
                    }
                }
                RoomWalls.State.NO_PERMISSION -> pinHere("Allow spatial data for your real walls")
                RoomWalls.State.NO_ROOM -> pinHere("Run Space Setup in the headset's Settings › Physical space")
                else -> pinHere("Your room's walls couldn't be read")
            }
        }
    }

    /** The walls read for a screen already hung on one; without them it floats. */
    private fun readWalls() {
        walls?.load { if (it == RoomWalls.State.READY) remake = true else floatAgain("Your wall couldn't be read, so the screen floats") }
    }

    private fun floatAgain(why: String) {
        place.mount = null
        remake = true
        say(why)
    }

    /** Told on the film's bar (FilmBar): the window that shows notices elsewhere is hidden during a film. */
    private fun say(title: String, detail: String? = null) = Notice.show(title, detail)

    private fun showWindow(show: Boolean) {
        if (show == windowShown) return
        windowShown = show
        window()?.setComponent(Visible(show))
    }

    private fun clearScreen() {
        if (screen == null && made == null) return
        carry.drop()
        // First, and it waits for the decoder: a screen unmade while the film is still being drawn onto it stops the app.
        Theater.surface?.let { s -> runCatching { Theater.player?.clearVideoSurface(s) } }
        Theater.surface = null
        listOfNotNull(captions, glow, bar, screen).forEach { runCatching { it.destroy() } }
        captions = null; glow = null; bar = null; screen = null
        PauseCard.shown = false
        barShown = true; barFrame = null
        screenCarried = false
        made = null; current = null
        follow.stop()
    }

    private var lastHead: Pose? = null
    private var lastHeadAt = 0L
    /** The size whose "wall holds up to" was said, so it's said once. */
    private var toldCut = -1

    /** The headset's own Reset View seen as a jump no head makes (ResetWatch): the SDK doesn't always tell of one. */
    private fun watchForReset() {
        val head = scene.getViewerPose()
        val now = SystemClock.uptimeMillis()
        val was = lastHead
        val gap = now - lastHeadAt
        lastHead = head; lastHeadAt = now
        if (was != null && ResetWatch.isReset(was.t, level(was.forward()), head.t, level(head.forward()), gap)) resetView()
    }

    companion object {
        /** Where to Watch with a ray: ahead, and under your eyes. Its foot stays clear of the bar, which is nearer and takes the pointer. */
        const val PICKER_M = 1.3f
        const val PICKER_BELOW_M = -0.06f

        /** The film's bar with a ray: ahead, and under your eyes. */
        const val BAR_M = 0.8f
        const val BAR_BELOW_M = 0.36f

        /** The player's questions, in the host window just above the bar. */
        const val MENU_M = 0.95f
        const val MENU_BELOW_M = 0.12f
        const val MENU_SCALE = 0.42f

        /** Captions in 180° and 360°: ahead, and under your eyes. */
        const val SPHERE_CAPTIONS_M = 2.5f
        const val SPHERE_CAPTIONS_BELOW_M = 0.55f

        /** The screen being made and its kind of picture, for the panels' settings, which the SDK asks for as it makes them. */
        @Volatile var current: TheaterGeometry.Spec? = null
        @Volatile var currentFormat: StereoDetect.Format = StereoDetect.Format.FLAT
    }
}
