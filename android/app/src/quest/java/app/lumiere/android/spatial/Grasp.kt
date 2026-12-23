package app.lumiere.android.spatial

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import kotlin.math.abs
import kotlin.math.exp

/**
 * What a closing hand takes hold of, and where that goes as the hand moves (Carry does the moving). Near, the hand
 * closes on it or just past its edge, and it goes where the hand goes. From afar the hand is raised and pointing at it,
 * and it swings as on the end of a pole. It always turns to face you, and keeps a sensible distance from your eyes.
 */
object Grasp {
    /** Something to take hold of: its pose (depth along its own Z) and its size as seen. */
    data class Body(val key: Int, val pose: Pose, val widthM: Float, val heightM: Float)

    /** What a closing hand took: [near] round it, or pointed at from afar. */
    data class Taken(val body: Body, val near: Boolean)

    /** Within reach: a hand this far past its edges, this far before or behind its face, closes on it. */
    const val EDGE_M = 0.08f
    const val DEPTH_M = 0.19f
    /** Farther under it: a hand reaches up, and its own place is at the wrist, well below the fingers that close. */
    const val UNDER_M = 0.17f
    /** Pointed at: this far past its edges, out to this far. */
    const val RAY_EDGE_M = 0.04f
    const val RAY_M = 12f
    /** At most this far under your eyes, a hand can reach for something far off: lower is a lap, where hands rest and hold things. */
    const val RAISED_M = 0.45f
    /** And no nearer to them than this: at your face it's a cup, or your glasses. */
    const val AT_FACE_M = 0.22f

    /** How far from [b]'s face a hand at [hand] is, when it's round [b] (over its face, or just past an edge); else null. */
    fun around(b: Body, hand: Vector3): Float? {
        val l = b.pose.inverse() * hand
        val edge = if (l.y < 0f) UNDER_M else EDGE_M
        if (abs(l.x) > b.widthM / 2 + EDGE_M || abs(l.y) > b.heightM / 2 + edge || abs(l.z) > DEPTH_M) return null
        return abs(l.z)
    }

    /** How far along a ray from [from] toward [dir] (of length 1) it meets [b]'s face, edges a little generous; else null. */
    fun pointedAt(b: Body, from: Vector3, dir: Vector3): Float? {
        val n = b.pose.q * Vector3(0f, 0f, 1f)
        val facing = n.dot(dir)
        if (abs(facing) < 1e-4f) return null
        val t = n.dot(b.pose.t - from) / facing
        if (t <= 0f || t > RAY_M) return null
        val l = b.pose.inverse() * (from + dir * t)
        if (abs(l.x) > b.widthM / 2 + RAY_EDGE_M || abs(l.y) > b.heightM / 2 + RAY_EDGE_M) return null
        return t
    }

    /**
     * What a hand closing at [hand] and pointing along [dir] takes, your eyes at [eye]: the nearest face it's round,
     * else, raised, the nearest thing it points at.
     */
    fun take(bodies: List<Body>, hand: Vector3, dir: Vector3, eye: Vector3): Taken? {
        bodies.mapNotNull { b -> around(b, hand)?.let { b to it } }.minByOrNull { it.second }?.let { return Taken(it.first, near = true) }
        if (hand.y < eye.y - RAISED_M || (hand - eye).length() < AT_FACE_M) return null
        return bodies.mapNotNull { b -> pointedAt(b, hand, dir)?.let { b to it } }.minByOrNull { it.second }?.let { Taken(it.first, near = false) }
    }

    /** Where something taken at [was], with the hand at [from], goes now the hand is at [now]. */
    fun carried(was: Vector3, from: Pose, now: Pose, near: Boolean): Vector3 =
        if (near) was + (now.t - from.t) else now.t + now.q * (from.q.inverse() * (was - from.t))

    /** [at] kept between [nearestM] and [farthestM] from your eyes at [eye], along the same line. */
    fun kept(at: Vector3, eye: Vector3, nearestM: Float, farthestM: Float): Vector3 {
        val d = at - eye
        val len = d.length()
        if (len < 1e-4f) return eye + Vector3(0f, 0f, nearestM)
        val k = len.coerceIn(nearestM, farthestM)
        return if (k == len) at else eye + d * (k / len)
    }

    /** Turned to face your eyes at [eye], upright. */
    fun facing(at: Vector3, eye: Vector3): Quaternion = Quaternion.fromDirection((at - eye).normalize())

    /**
     * The share of the way to the hand's place that something carried goes in [dtS] seconds: a hand's tremor is
     * smoothed, and a slow frame doesn't leave it behind.
     */
    fun ease(dtS: Float, tauS: Float): Float = if (tauS <= 0f) 1f else (1f - exp(-dtS.coerceIn(0f, 0.25f) / tauS))

    /** How near and far each may be put. */
    const val CONTROLS_NEAREST_M = 0.25f
    const val CONTROLS_FARTHEST_M = 1.4f
    const val SCREEN_NEAREST_M = 0.6f
    const val SCREEN_FARTHEST_M = 15f
    /** Smoothing: barely any in your hand, a little more at the end of a reach. */
    const val NEAR_TAU_S = 0.025f
    const val FAR_TAU_S = 0.06f
}
