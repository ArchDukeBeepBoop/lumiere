package app.lumiere.android.spatial

import android.os.SystemClock
import android.util.Log
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Hand
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Query
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.runtime.Scene
import com.meta.spatial.toolkit.AvatarBody
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.ControllerType
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.getAbsoluteTransform
import kotlin.math.acos

/**
 * Carries what floats in the theater, the screen in your room and the controls as one, with a hand closed on it (Fist)
 * or a controller's grip. Each take, miss and let-go is told in the log as "hands:".
 */
class Carry(private val scene: Scene, private val fingers: Fingers) {
    enum class Group(val label: String) { SCREEN("the screen"), CONTROLS("the controls") }

    /** Something to take hold of: its entity, its size as seen, and what moves with it. */
    class Part(val entity: Entity, val widthM: Float, val heightM: Float, val group: Group)

    /** Asked every frame: what can be taken hold of now. */
    var parts: () -> List<Part> = { emptyList() }
    /** All that moves with a group: the controls move as one, the bar even while it's hidden. */
    var members: (Group) -> List<Entity> = { emptyList() }
    /** Told once something carried is set down. */
    var setDown: (Group) -> Unit = {}

    /** What's being carried now, if anything. */
    val holding: Group? get() = hold?.group

    private class Hold(val source: Entity, val who: String, val group: Group, val near: Boolean, val from: Pose, val was: Vector3) {
        var now: Vector3 = was
        var seenMs = 0L
        val starts = HashMap<Entity, Vector3>()
        val lifted = HashMap<Entity, Vector3>()
    }

    private val fists = HashMap<Long, Fist>()
    private val closing = Closing()
    private var hold: Hold? = null
    private var toldMisses = 0
    private var lastFrameMs = 0L

    fun frame() {
        val nowMs = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0f else (nowMs - lastFrameMs) / 1000f
        lastFrameMs = nowMs
        val eye = scene.getViewerPose().t
        val body = avatar()
        for (e in Query.where { has(Controller.id) }.eval()) {
            val c = e.getComponent<Controller>()
            val shut = shut(e, c, body, nowMs)
            if (closing.follow(e.id, shut) && hold == null) take(e, c, body, eye, nowMs)
            val h = hold
            if (h?.source == e && shut != null) { h.seenMs = nowMs; if (!shut) letGo(nowMs, keep = true) }
        }
        val h = hold ?: return
        // Out of the headset's sight it may be back in a moment, as when one hand passes before the other.
        if (h.seenMs == nowMs) move(h, eye, dt) else if (nowMs - h.seenMs > UNSEEN_MS) letGo(nowMs, keep = true)
    }

    /** Let go without keeping where it went: what was held is being unmade. */
    fun drop() { if (hold != null) letGo(SystemClock.uptimeMillis(), keep = false) }

    /** Whether a hand is closed, or a controller's grip held. Null while the headset doesn't see it. */
    private fun shut(e: Entity, c: Controller, body: AvatarBody?, nowMs: Long): Boolean? {
        if (c.isActive && c.type != ControllerType.HAND) return (c.buttonState and SQUEEZE) != 0
        val side = when (e) { body?.leftHand -> Hand.LEFT; body?.rightHand -> Hand.RIGHT; else -> null }
        val joints = side?.takeIf { c.isActive }?.let { fingers.of(scene, it) }
        if (joints == null) { fists.remove(e.id); return null }
        return fists.getOrPut(e.id) { Fist() }.follow(joints, nowMs)
    }

    private fun take(e: Entity, c: Controller, body: AvatarBody?, eye: Vector3, nowMs: Long) {
        val hand = runCatching { getAbsoluteTransform(e) }.getOrNull() ?: return
        val parts = runCatching { parts() }.getOrDefault(emptyList())
        val bodies = parts.mapIndexedNotNull { i, p ->
            runCatching { Grasp.Body(i, p.entity.getComponent<Transform>().transform, p.widthM, p.heightM) }.getOrNull()
        }
        val dir = hand.forward().normalize()
        val who = who(e, c, body)
        val how = fists[e.id]?.let { ", its fingers bent ${it.told()}" }.orEmpty()
        val taken = Grasp.take(bodies, hand.t, dir, eye)
        if (taken == null) { tellMiss(who, how, hand.t, dir, eye, bodies, parts); return }
        begin(e, who, parts[taken.body.key].group, taken, hand, nowMs)
        val at = if (taken.near) Grasp.around(taken.body, hand.t)?.let { "in hand, ${"%.2f".format(it)} m from its face" }
            else Grasp.pointedAt(taken.body, hand.t, dir)?.let { "from afar, ${"%.2f".format(it)} m off" }
        Log.i("Lumiere", "hands: $who took ${parts[taken.body.key].group.label} $at$how; ${whereHand(hand.t, dir, eye)}")
    }

    private fun begin(source: Entity, who: String, group: Group, taken: Grasp.Taken, hand: Pose, nowMs: Long) {
        val h = Hold(source, who, group, taken.near, hand, taken.body.pose.t)
        for (m in runCatching { members(group) }.getOrDefault(emptyList())) runCatching {
            h.starts[m] = m.getComponent<Transform>().transform.t
            // Lifted a little in the hand, as Horizon OS lifts its own windows.
            if (group == Group.CONTROLS) m.tryGetComponent<Scale>()?.scale?.let { s -> h.lifted[m] = s; m.setComponent(Scale(s * LIFT)) }
        }
        hold = h
        Press.carry(nowMs, true)
        Sounds.lifted()
    }

    private fun move(h: Hold, eye: Vector3, dt: Float) {
        val hand = runCatching { getAbsoluteTransform(h.source) }.getOrNull() ?: return
        val screen = h.group == Group.SCREEN
        val target = Grasp.kept(Grasp.carried(h.was, h.from, hand, h.near), eye,
            if (screen) Grasp.SCREEN_NEAREST_M else Grasp.CONTROLS_NEAREST_M, if (screen) Grasp.SCREEN_FARTHEST_M else Grasp.CONTROLS_FARTHEST_M)
        h.now = h.now + (target - h.now) * Grasp.ease(dt, if (h.near) Grasp.NEAR_TAU_S else Grasp.FAR_TAU_S)
        val delta = h.now - h.was
        for (m in runCatching { members(h.group) }.getOrDefault(emptyList())) runCatching {
            // One that opened while carried goes on from where it opened.
            val start = h.starts.getOrPut(m) { m.getComponent<Transform>().transform.t - delta }
            val at = start + delta
            m.setComponent(Transform(Pose(at, Grasp.facing(at, eye))))
        }
        if (!screen) FilmBar.wake()
    }

    private fun letGo(nowMs: Long, keep: Boolean) {
        val h = hold ?: return
        hold = null
        h.lifted.forEach { (m, s) -> runCatching { m.setComponent(Scale(s)) } }
        Press.carry(nowMs, false)
        if (!keep) return
        Sounds.setDown()
        Log.i("Lumiere", "hands: ${h.who} set ${h.group.label} down, ${"%.2f".format((h.now - h.was).length())} m from where it was taken")
        runCatching { setDown(h.group) }.onFailure { Log.w("Lumiere", "set down", it) }
    }

    private fun avatar(): AvatarBody? = runCatching { Query.where { has(AvatarBody.id) }.eval().firstOrNull()?.getComponent<AvatarBody>() }.getOrNull()

    /** "left hand", "right controller", where the avatar says which is which. */
    private fun who(e: Entity, c: Controller, body: AvatarBody?): String {
        val side = when (e) { body?.leftHand -> "left "; body?.rightHand -> "right "; else -> "" }
        return side + if (c.type == ControllerType.HAND) "hand" else "controller"
    }

    private fun tellMiss(who: String, how: String, hand: Vector3, dir: Vector3, eye: Vector3, bodies: List<Grasp.Body>, parts: List<Part>) {
        if (toldMisses >= MOST_TOLD) return
        toldMisses++
        val nearest = bodies.minByOrNull { (it.pose.t - hand).length() }
        val what = nearest?.let { b ->
            val l = b.pose.inverse() * hand
            "nearest ${parts[b.key].group.label}, the hand at (${"%.2f, %.2f, %.2f".format(l.x, l.y, l.z)}) in its frame, " +
                "${"%.0f".format(angle(dir, (b.pose.t - hand).normalize()))}° off pointing at it"
        } ?: "nothing to carry"
        Log.i("Lumiere", "hands: $who closed on nothing$how: $what; ${whereHand(hand, dir, eye)}")
    }

    /** Where the hand is from your eyes, and how far its pointing is off the line through it. */
    private fun whereHand(hand: Vector3, dir: Vector3, eye: Vector3): String {
        val d = hand - eye
        return "hand ${"%.2f".format(d.length())} m from your eyes, ${"%.2f".format(-d.y)} m under them, " +
            "pointing ${"%.0f".format(angle(dir, d.normalize()))}° off the line through it"
    }

    private fun angle(a: Vector3, b: Vector3): Float = Math.toDegrees(acos(a.dot(b).coerceIn(-1f, 1f)).toDouble()).toFloat()

    companion object {
        /** Either controller's grip. */
        val SQUEEZE = ButtonBits.ButtonSqueezeL or ButtonBits.ButtonSqueezeR
        /** How much bigger the controls are while held. */
        const val LIFT = 1.03f
        /** How long what's held waits for a hand out of sight. */
        const val UNSEEN_MS = 400L
        /** The most lines told about closing on nothing in one visit. */
        const val MOST_TOLD = 60
    }
}
