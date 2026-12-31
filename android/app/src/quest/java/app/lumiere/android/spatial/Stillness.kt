package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3
import kotlin.math.acos

/**
 * Whether the headset lies somewhere with nobody in it. A worn head never holds still: breath and pulse alone move it.
 * Turning level is left out, because a headset that can't see drifts that way by itself.
 */
class Stillness(private val note: (String) -> Unit = {}) {
    private class Look(val at: Vector3, val up: Vector3, val ms: Long)
    private var first: Look? = null
    private var last = 0L
    private var movedM = 0f
    private var tilted = 0f
    private var noted = 0L
    /** It moved at least once: a view that never has is one not yet tracked. */
    private var worn = false

    fun reset() { first = null; worn = false }

    /** One look at the head. True once, when it has lain still for [STILL_MS]. */
    fun lies(at: Vector3, up: Vector3, nowMs: Long): Boolean {
        val from = first
        if (from == null || nowMs - last > GAP_MS) { begin(at, up, nowMs); return false }
        last = nowMs
        movedM = maxOf(movedM, (at - from.at).length())
        tilted = maxOf(tilted, degrees(from.up, up))
        if (movedM > MOVE_M || tilted > TILT_DEGREES) {
            // The nearest misses, for setting the limits by.
            if (nowMs - from.ms >= NEAR_MS && nowMs - noted >= NOTE_MS) { noted = nowMs; note("still for ${nowMs - from.ms} ms, then ${size()}") }
            worn = true
            begin(at, up, nowMs)
            return false
        }
        if (!worn || nowMs - from.ms < STILL_MS) return false
        note("lay still: ${size()}")
        reset()
        return true
    }

    private fun size() = "%.2f mm, %.3f degrees".format(java.util.Locale.ROOT, movedM * 1000, tilted)

    private fun begin(at: Vector3, up: Vector3, ms: Long) { first = Look(at, up, ms); last = ms; movedM = 0f; tilted = 0f }

    companion object {
        const val STILL_MS = 10_000L
        const val MOVE_M = 0.0015f
        const val TILT_DEGREES = 0.15f
        /** Looks further apart than this prove nothing. */
        const val GAP_MS = 1_000L
        private const val NEAR_MS = 3_000L
        private const val NOTE_MS = 30_000L

        private fun degrees(a: Vector3, b: Vector3): Float {
            // Of a small angle the cosine is all rounding: the distance between the two is the angle itself.
            val apart = (a - b).length()
            return Math.toDegrees(if (apart < 0.1f) apart.toDouble() else acos((1f - apart * apart / 2).coerceIn(-1f, 1f)).toDouble()).toFloat()
        }
    }
}
