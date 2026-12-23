package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3

/**
 * Whether the view jumped as a Reset View moves it: half a metre, or a turn of 50°, between two looks a tenth of a
 * second apart. A quick look turns a head about 20° in that time. Looks further apart prove nothing, since you may have
 * moved while the app stood still (the Meta menu open, the headset off).
 */
object ResetWatch {
    const val JUMP_M = 0.5f
    const val TURN_DEGREES = 50f
    const val MAX_GAP_MS = 250L

    fun isReset(wasAt: Vector3, wasAhead: Vector3, at: Vector3, ahead: Vector3, gapMs: Long = 100L): Boolean {
        if (gapMs > MAX_GAP_MS) return false
        val dx = at.x - wasAt.x; val dz = at.z - wasAt.z
        if (dx * dx + dz * dz >= JUMP_M * JUMP_M) return true
        val dot = (wasAhead.x * ahead.x + wasAhead.z * ahead.z).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(dot).toDouble()) >= TURN_DEGREES
    }
}
